#!/usr/bin/python3
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
"""fsagent: in-guest agent of a Managed File Shares gateway (Debian 13, Samba on btrfs, flavour "samba", DESIGN 3.4).

Shipped by the plugin through the guest-agent file write, so its version matches the plugin. Standard library only. Idempotent. One JSON
document on stdout; a failure is a message on stderr and exit 1. No secret is ever an argument: a password is read from a root-only file.

  version | bootstrap | apply <desired.json> | status | dfree <dir>
  join --realm R --user U --secret-file F [--ou OU] [--admin-group G]
  leave <request.json> | preflight <request.json>
  snapshot create|delete --token T | restore --share S --token T --dest D [--path REL]
"""
import base64
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time

AGENT_VERSION = "1.0.0"
AGENT_PATH = "/usr/local/sbin/fsagent"
DFREE_PATH = "/usr/local/sbin/fsagent-dfree"  # Samba runs a dfree command as one file, without a shell: this wrapper adds the sudo
STATE = "/var/lib/fsagent"
RUN = "/run/fsagent"
LOG = "/var/log/fsagent.log"
SHARES = "/srv/shares"
SNAPDIR = SHARES + "/.snapshots"
SNAPFMT = "@GMT-%Y.%m.%d-%H.%M.%S"
LABEL = "fsdata"
SMB_CONF = "/etc/samba/smb.conf"
NETWORK_FILE = "/etc/systemd/network/10-fsagent.network"
TOKEN_RE = re.compile(r"^@GMT-\d{4}\.\d{2}\.\d{2}-\d{2}\.\d{2}\.\d{2}$")
NAME_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$")
DEST_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
FULL, MODIFY, READ = "FA", "0x1301bf", "0x1200a9"


class AgentError(Exception):
    pass


# ---------------------------------------------------------------- helpers

def log(msg):
    try:
        with open(LOG, "a") as f:
            f.write("%s %s\n" % (time.strftime("%Y-%m-%dT%H:%M:%S"), msg))
        if os.path.getsize(LOG) > 2000000:
            os.replace(LOG, LOG + ".1")
    except OSError:
        pass


def run(argv, timeout=120, stdin=None, env=None):
    """Runs a command without a shell; returns (returncode, stdout, stderr). A timeout is rc 124."""
    try:
        p = subprocess.run(argv, capture_output=True, text=True, timeout=timeout, input=stdin, env=env)
        return p.returncode, p.stdout, p.stderr
    except subprocess.TimeoutExpired:
        return 124, "", "timed out after %ss" % timeout
    except FileNotFoundError:
        return 127, "", "%s not found" % argv[0]


def must(argv, timeout=120, what=None):
    rc, out, err = run(argv, timeout)
    if rc != 0:
        raise AgentError("%s failed: %s" % (what or " ".join(argv[:3]), (err or out).strip()[:400]))
    return out


def write_file(path, text, mode=0o644):
    """Atomic write; returns True when the content changed."""
    try:
        if open(path).read() == text:
            return False
    except OSError:
        pass
    os.makedirs(os.path.dirname(path), exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(path))
    with os.fdopen(fd, "w") as f:
        f.write(text)
    os.chmod(tmp, mode)
    os.replace(tmp, path)
    return True


def read_json(path, default=None):
    try:
        with open(path) as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_json(path, obj, mode=0o600):
    write_file(path, json.dumps(obj, indent=1, sort_keys=True) + "\n", mode)


def read_secret(path):
    with open(path) as f:
        s = f.read()
    return s[:-1] if s.endswith("\n") else s


def listify(v):
    if v is None or v == "":
        return []
    if isinstance(v, str):
        return [x.strip() for x in re.split(r"[,\s]+", v) if x.strip()]
    return [str(x) for x in v]


def tcp_ok(host, port, timeout=2.5):
    try:
        with socket.create_connection((host, int(port)), timeout=timeout):
            return True
    except OSError:
        return False


def tcp_many(host_ports, timeout=2.5):
    """Probes (host, port) pairs in parallel; returns {(host, port): bool}."""
    res = {}

    def one(hp):
        res[hp] = tcp_ok(hp[0], hp[1], timeout)
    ts = [threading.Thread(target=one, args=(hp,)) for hp in host_ports]
    for t in ts:
        t.start()
    for t in ts:
        t.join()
    return res


def service_active(name):
    return run(["systemctl", "is-active", "--quiet", name], 20)[0] == 0


def svc_on(*names):
    """Enables and starts what is not already. --no-reload: a daemon-reload while the guest agent runs this very command froze the guest
    agent in the lab, so units are never reloaded needlessly."""
    for n in names:
        if run(["systemctl", "is-enabled", "--quiet", n], 20)[0] != 0 or not service_active(n):
            run(["systemctl", "enable", "--now", "--no-reload", n], 60)


def svc_off(*names):
    for n in names:
        if run(["systemctl", "is-enabled", "--quiet", n], 20)[0] == 0 or service_active(n):
            run(["systemctl", "disable", "--now", "--no-reload", n], 60)


# ---------------------------------------------------------------- pure helpers (unit tested)

def dn_to_ou_path(ou):
    """'OU=Servers,OU=IT,DC=corp,DC=example' -> 'IT/Servers' (the form of net ads join createcomputer=); 'IT/Servers' stays."""
    ou = (ou or "").strip()
    if not ou:
        return ""
    if "=" not in ou:
        return ou.strip("/")
    parts = []
    for comp in re.split(r"(?<!\\),", ou):
        k, _, v = comp.strip().partition("=")
        if k.upper() == "OU":
            parts.append(v)
        elif k.upper() != "DC":
            raise AgentError("The OU must be made of OU= components, found %s=" % k)
    return "/".join(reversed(parts))


def netbios_name(hostname):
    return re.sub(r"[^A-Za-z0-9-]", "", hostname.split(".")[0]).upper()[:15]


def sddl_aces(sddl):
    """(header, [ace,...]) of a DACL; the header is everything before the first ACE."""
    i = sddl.find("(")
    if i < 0:
        return sddl, []
    return sddl[:i], re.findall(r"\([^)]*\)", sddl)


def ace_key(ace):
    f = ace.strip("()").split(";")
    return (f[0], f[1], f[2].upper(), f[5] if len(f) > 5 else "")


def merge_sddl(current, wanted_aces):
    """Adds the missing ACEs after the existing ones; never removes or reorders one (re-apply, never strip)."""
    head, aces = sddl_aces(current)
    have = {ace_key(a) for a in aces}
    for a in wanted_aces:
        if ace_key(a) not in have:
            aces.append(a)
            have.add(ace_key(a))
    return head + "".join(aces)


def inherited_sddl(parent):
    """SDDL Windows gives a new folder under parent: its inheritable ACEs, marked inherited (ID), IO dropped for folder ACEs."""
    head, aces = sddl_aces(parent)
    out = []
    for a in aces:
        f = a.strip("()").split(";")
        t = re.findall("..", f[1].upper())
        if "CI" in t and "NP" in t:
            fl = "ID"
        elif "CI" in t:  # CREATOR OWNER/GROUP stay inherit-only
            fl = "".join(x for x in t if x not in ("IO", "ID")) + ("IOID" if f[5] in ("CO", "CG") else "ID")
        elif "OI" in t and "NP" not in t:
            fl = "OIIOID"
        else:
            continue
        out.append("(%s)" % ";".join([f[0], fl] + f[2:]))
    i = head.find("D:")
    return (head[:i] if i > 0 else "O:BAG:DU") + "D:AI" + "".join(out)


def acl_aces(acl, admin_sid=None, base=True):
    """ACEs for a share root from {'fullcontrol':[sid],'change':[sid],'read':[sid]} (already resolved to SIDs); one ACE per trustee and mask."""
    aces = ["(A;OICI;FA;;;BA)", "(A;OICI;FA;;;SY)", "(A;OICIIO;FA;;;CO)"] if base else []
    for mask, sids in ((FULL, acl.get("fullcontrol", []) + ([admin_sid] if admin_sid else [])), (MODIFY, acl.get("change", [])), (READ, acl.get("read", []))):
        for sid in sids:
            ace = "(A;OICI;%s;;;%s)" % (mask, sid)
            if ace not in aces:
                aces.append(ace)
    return aces


def render_network(nic, net, dns, realm):
    lines = ["[Match]", "Name=%s" % nic, "", "[Network]"]
    if net.get("mode") == "static":
        prefix = netmask_prefix(net.get("netmask"))
        lines.append("Address=%s/%d" % (net["address"], prefix))
        if net.get("gateway"):
            lines.append("Gateway=%s" % net["gateway"])
    else:
        lines.append("DHCP=ipv4")
    for d in dns:
        lines.append("DNS=%s" % d)
    if realm:
        lines.append("Domains=%s" % realm.lower())
    lines += ["IPv6AcceptRA=no", "LinkLocalAddressing=no", ""]
    if net.get("mode") != "static":
        lines += ["[DHCPv4]", "UseDNS=%s" % ("no" if dns else "yes"), ""]
    return "\n".join(lines)


def netmask_prefix(mask):
    if mask is None:
        raise AgentError("A static address needs a netmask")
    mask = str(mask)
    if mask.isdigit():
        return int(mask)
    return sum(bin(int(o)).count("1") for o in mask.split("."))


def render_nft(cidrs, dead=()):
    v4 = [c for c in cidrs if ":" not in c]
    v6 = [c for c in cidrs if ":" in c]
    rules = ["iif lo accept", "ct state established,related accept", "ct state invalid drop", "meta l4proto icmp accept",
             "meta l4proto ipv6-icmp accept", "udp sport 67 udp dport 68 accept", "udp sport 547 udp dport 546 accept",
             "tcp dport 139 reject with tcp reset"]
    if v4:
        rules.append("ip saddr { %s } tcp dport 445 accept" % ", ".join(v4))
    if v6:
        rules.append("ip6 saddr { %s } tcp dport 445 accept" % ", ".join(v6))
    out = ("#!/usr/sbin/nft -f\n# managed by fsagent\nflush ruleset\ntable inet fsagent {\n  chain input {\n    type filter hook input priority 0; policy drop;\n"
           + "".join("    %s\n" % r for r in rules) + "  }\n")
    if dead:  # addresses of a domain controller the customer did not give us: fail at once instead of hanging every lookup (S1)
        out += "  chain output {\n    type filter hook output priority 0; policy accept;\n    ip daddr { %s } reject\n  }\n" % ", ".join(dead)
    return out + "}\n"


def render_smb_conf(hostname, directory, shares, snapshots, dfree):
    """The whole smb.conf. Without a joined directory nothing is exported (shares need the directory)."""
    g = ["[global]", "   netbios name = %s" % netbios_name(hostname)]
    joined = bool(directory and directory.get("realm") and directory.get("netbios"))
    if joined:
        g += ["   server role = member server", "   security = ADS", "   workgroup = %s" % directory["netbios"], "   realm = %s" % directory["realm"].upper(),
              "   kerberos method = secrets and keytab", "   winbind use default domain = yes", "   winbind refresh tickets = yes",
              "   winbind enum users = no", "   winbind enum groups = no", "   winbind offline logon = yes",
              "   idmap config * : backend = autorid", "   idmap config * : range = 100000-999999", "   idmap config * : rangesize = 100000",
              "   client netlogon ping protocol = ldap", "   template shell = /bin/false", "   template homedir = /nonexistent"]
        if directory.get("passwordServer"):  # only while joining: see cmd_join
            g.append("   password server = %s" % " ".join(directory["passwordServer"]))
    else:
        g += ["   server role = standalone server", "   security = user", "   workgroup = WORKGROUP"]
    g += ["   disable netbios = yes", "   smb ports = 445", "   server min protocol = SMB3_00", "   server signing = mandatory",
          "   server smb encrypt = desired", "   restrict anonymous = 2", "   map to guest = never", "   load printers = no", "   printing = bsd",
          "   printcap name = /dev/null", "   disable spoolss = yes", "   log file = /var/log/samba/log.%m", "   max log size = 5000", "   logging = file",
          "   vfs objects = acl_xattr", "   acl_xattr:ignore system acls = yes", "   map acl inherit = yes", "   store dos attributes = yes",
          "   ea support = yes", "   unix extensions = no", "   access based share enum = yes", "   dfree cache time = 10", ""]
    out = "\n".join(g) + "\n"
    if not joined:
        return out
    snapdir = (snapshots or {}).get("snapdir", SNAPDIR)
    fmt = (snapshots or {}).get("format", SNAPFMT)
    for s in shares:
        out += "[%s]\n   path = %s\n   comment = %s\n   read only = no\n   browseable = yes\n   hide unreadable = %s\n" % (
            s["name"], s["path"], re.sub(r"[\r\n]+", " ", s.get("description") or ""), "yes" if s.get("abe", True) else "no")
        out += ("   vfs objects = acl_xattr shadow_copy2\n   shadow:snapdir = %s/%s\n   shadow:mountpoint = %s\n   shadow:format = %s\n"
                "   shadow:localtime = no\n   shadow:sort = desc\n   dfree command = %s\n\n") % (snapdir, s["name"], s["path"], fmt, dfree)
    return out


def snapshot_token(now=None):
    return time.strftime(SNAPFMT, time.gmtime(now))


def safe_relpath(rel):
    rel = (rel or "").replace("\\", "/").strip("/")
    parts = [p for p in rel.split("/") if p not in ("", ".")]
    if any(p == ".." for p in parts):
        raise AgentError("The path must stay inside the share")
    return "/".join(parts)


# ---------------------------------------------------------------- storage

def lsblk():
    out = must(["lsblk", "-J", "-b", "-o", "NAME,PATH,TYPE,SIZE,FSTYPE,LABEL,MOUNTPOINTS"], 30, "lsblk")
    return json.loads(out).get("blockdevices", [])


def find_blank_disk():
    cands = []
    for d in lsblk():
        if d.get("type") != "disk" or d.get("children") or d.get("fstype"):
            continue
        if any(d.get("mountpoints") or []):
            continue
        rc, out, _ = run(["blkid", "-p", d["path"]], 20)
        if rc == 0 and out.strip():
            continue
        cands.append(d)
    if len(cands) != 1:
        raise AgentError("Expected exactly one blank data disk, found %d" % len(cands))
    return cands[0]


def ensure_data_disk():
    """Mounts the data disk at /srv/shares by label; formats a disk only when it is the single blank disk. Grows the file system online."""
    changes = []
    rc, dev, _ = run(["blkid", "-L", LABEL], 20)
    dev = dev.strip()
    if rc != 0 or not dev:
        d = find_blank_disk()
        must(["mkfs.btrfs", "-L", LABEL, d["path"]], 300, "mkfs.btrfs")
        run(["udevadm", "settle"], 30)
        dev = d["path"]
        changes.append("formatted %s" % dev)
    fstab = open("/etc/fstab").read()
    if "LABEL=%s " % LABEL not in fstab:
        with open("/etc/fstab", "a") as f:
            f.write("LABEL=%s %s btrfs noatime,nofail,x-systemd.device-timeout=60 0 0\n" % (LABEL, SHARES))
        run(["systemctl", "daemon-reload"], 30)  # needed once: the new mount unit
        changes.append("fstab")
    os.makedirs(SHARES, exist_ok=True)
    if run(["findmnt", "-n", SHARES], 20)[0] != 0:
        must(["mount", SHARES], 60, "mount")
        changes.append("mounted")
    run(["btrfs", "quota", "enable", "--simple", SHARES], 60)  # no-op when already on
    os.makedirs(SNAPDIR, exist_ok=True)
    os.chmod(SHARES, 0o755)
    # an RBD resize shows up after a rescan; growing is always safe
    try:
        with open("/sys/class/block/%s/device/rescan" % os.path.basename(os.path.realpath(dev)), "w") as f:
            f.write("1")
    except OSError:
        pass
    run(["btrfs", "filesystem", "resize", "max", SHARES], 60)
    return changes


def qgroups():
    """{subvolume id: (referenced, max_referenced or None)} from the simple quotas."""
    res = {}
    rc, out, _ = run(["btrfs", "qgroup", "show", "-re", "--raw", SHARES], 30)
    if rc != 0:
        return res
    for line in out.splitlines():
        f = line.split()
        if len(f) >= 4 and f[0].startswith("0/"):
            lim = f[3]
            res[int(f[0][2:])] = (int(f[1]), int(lim) if lim.isdigit() else None)
    return res


def subvolumes():
    """{path relative to /srv/shares: id}"""
    res = {}
    rc, out, _ = run(["btrfs", "subvolume", "list", SHARES], 30)
    for line in out.splitlines():
        m = re.match(r"ID (\d+) gen \d+ top level \d+ path (.+)$", line)
        if m:
            res[m.group(2)] = int(m.group(1))
    return res


def cmd_dfree(args):
    d = os.path.realpath(args[0] if args else ".")
    if d != SHARES and not d.startswith(SHARES + "/"):
        d = SHARES
    st = os.statvfs(d)
    total, avail = st.f_blocks * st.f_frsize // 1024, st.f_bavail * st.f_frsize // 1024
    rc, out, _ = run(["btrfs", "inspect-internal", "rootid", d], 10)
    if rc == 0 and out.strip().isdigit():
        used_lim = qgroups().get(int(out.strip()))
        if used_lim and used_lim[1]:
            total_q = used_lim[1] // 1024
            avail = min(max(0, total_q - (used_lim[0] + 1023) // 1024), avail)
            total = total_q
    print("%d %d" % (total, avail))


# ---------------------------------------------------------------- system config

def primary_nic():
    for n in sorted(os.listdir("/sys/class/net")):
        if n != "lo" and os.path.exists("/sys/class/net/%s/device" % n):
            return n
    raise AgentError("No network interface found")


def apply_network(d):
    changes = []
    net = d.get("network") or {}
    ident = d.get("identity") or {}
    dns = listify(net.get("dns"))
    realm = (d.get("directory") or {}).get("realm") or ""
    nic = primary_nic()
    if net.get("mode") == "static" and not net.get("address"):
        raise AgentError("A static network needs an address")
    if write_file(NETWORK_FILE, render_network(nic, net, dns, realm)):
        run(["networkctl", "reload"], 30)
        run(["networkctl", "reconfigure", nic], 30)
        changes.append("network")
    host = ident.get("hostname")
    if host:
        if run(["hostname"], 10)[1].strip() != host:
            must(["hostnamectl", "set-hostname", host], 30)
            changes.append("hostname")
        fqdn = ident.get("fqdn") or host
        hosts = open("/etc/hosts").read()
        block = "# fsagent\n127.0.1.1 %s %s\n# /fsagent\n" % (fqdn, host)
        new = re.sub(r"# fsagent\n.*?# /fsagent\n", "", hosts, flags=re.S).rstrip("\n") + "\n" + block
        if new != hosts:
            write_file("/etc/hosts", new)
    if dns and write_file("/etc/chrony/conf.d/fsagent.conf", "".join("server %s iburst\n" % s for s in dns)):
        run(["systemctl", "restart", "chrony"], 60)
        changes.append("time")
    return changes


def dc_extra_addrs(names, dcs):
    """Addresses a controller's DNS name has besides those the customer gave (a multi-homed controller). Samba 4.22 walks them in turn and
    a connect to an unreachable one takes minutes; a reject makes it fail in a millisecond."""
    extra = set()
    for ip, name in names.items():
        out = run(["dig", "+short", "+time=3", "+tries=1", "A", name, "@%s" % ip], 15)[1]
        extra.update(a for a in out.split() if re.match(r"^\d+\.\d+\.\d+\.\d+$", a) and a not in dcs)
    return sorted(extra)


def apply_firewall(d, dead=()):
    cidrs = listify((d.get("firewall") or {}).get("smbFrom"))
    if not cidrs:  # the connected subnet only, never everybody
        rc, out, _ = run(["ip", "-j", "-4", "route", "show", "scope", "link"], 10)
        try:
            cidrs = [r["dst"] for r in json.loads(out) if "/" in r.get("dst", "")]
        except ValueError:
            cidrs = []
    if write_file("/etc/nftables.conf", render_nft(cidrs, dead), 0o644):
        must(["nft", "-f", "/etc/nftables.conf"], 30, "nft")
        svc_on("nftables")
        return ["firewall"]
    if run(["nft", "list", "table", "inet", "fsagent"], 10)[0] != 0:
        must(["nft", "-f", "/etc/nftables.conf"], 30, "nft")
    return []


def load_directory():
    return read_json(STATE + "/directory.json", {})


def pin_dcs(names):
    """/etc/hosts entries 'ip dc-fqdn' for the domain controllers the customer gave us. A multi-homed controller registers addresses this
    network cannot reach, and Samba tries the DNS answers in turn: with an unreachable one first, a join waits for minutes (S1)."""
    hosts = open("/etc/hosts").read()
    block = "# fsagent-dc\n" + "".join("%s %s %s\n" % (ip, n, n.split(".")[0]) for ip, n in sorted(names.items()) if n) + "# /fsagent-dc\n"
    new = re.sub(r"# fsagent-dc\n.*?# /fsagent-dc\n", "", hosts, flags=re.S).rstrip("\n") + "\n" + (block if names else "")
    write_file("/etc/hosts", new)


def write_krb5(realm, dcs):
    kdc = "".join("    kdc = %s\n" % d for d in dcs)
    write_file("/etc/krb5.conf", "[libdefaults]\n  default_realm = %s\n  dns_lookup_realm = false\n  dns_lookup_kdc = true\n  rdns = false\n"
               "[realms]\n  %s = {\n%s  }\n" % (realm.upper(), realm.upper(), kdc))


# ---------------------------------------------------------------- shares

DOMAIN_ALIASES = {"512": "DA", "513": "DU", "514": "DG"}


def sid_alias(sid, own_domain_sid):
    """Samba prints the well-known groups of its own domain as aliases (DU, DA, DG); use the same spelling so a re-apply recognises the ACE."""
    m = re.match(r"^(S-1-5-21-\d+-\d+-\d+)-(\d+)$", sid)
    if m and m.group(1) == own_domain_sid and m.group(2) in DOMAIN_ALIASES:
        return DOMAIN_ALIASES[m.group(2)]
    return sid


def resolve_sid(name):
    name = name.strip()
    if not re.match(r"^S-\d-\d+(-\d+)+$", name):
        rc, out, err = run(["wbinfo", "-n", name], 30)
        if rc != 0 or not out.strip():
            raise AgentError('Cannot resolve "%s" to a directory account (is the directory reachable?)' % name)
        name = out.split()[0]
    own = run(["wbinfo", "--own-domain-sid"], 20)[1].strip()
    return sid_alias(name, own)


def apply_share_root(share, directory):
    """Sets or extends the NT ACL of a new or re-applied share root."""
    st = read_json("%s/shares/%s.json" % (STATE, share["name"]), {})
    gen = int(share.get("aclGeneration") or 0)
    if st.get("aclGeneration") is not None and gen <= st["aclGeneration"]:
        return
    acl = share.get("acl") or {}
    resolved = {k: [resolve_sid(n) for n in listify(acl.get(k))] for k in ("fullcontrol", "change", "read")}
    admin = directory.get("adminGroup")
    admin_sid = resolve_sid(admin) if admin else None
    path = share["path"]
    first = "aclGeneration" not in st
    rc, cur, _ = run(["samba-tool", "ntacl", "get", path, "--as-sddl"], 60)
    if first or rc != 0 or not cur.strip():
        sddl = "O:BAG:DUD:PAI" + "".join(acl_aces(resolved, admin_sid, True))
    else:
        sddl = merge_sddl(cur.strip(), acl_aces(resolved, admin_sid, False))
    must(["samba-tool", "ntacl", "set", sddl, path], 60, "setting the share permissions")
    st["aclGeneration"] = gen
    write_json("%s/shares/%s.json" % (STATE, share["name"]), st)


def apply_shares(d, directory):
    """Creates what is missing, applies quotas and root permissions, removes what is listed; returns (active shares, results, removed)."""
    section = d.get("shares") or {}
    items = section.get("items") or []
    remove = section.get("remove") or []
    os.makedirs(STATE + "/shares", exist_ok=True)
    joined = bool(directory.get("netbios"))
    results, active = {}, []
    for it in items:
        name = it.get("name", "")
        if not NAME_RE.match(name) or name.lower() in ("global", "homes", "printers", "ipc", "admin", "c"):
            results[name] = "The share name %r is not valid" % name
            continue
        it["path"] = "%s/%s" % (SHARES, name)
        try:
            if not joined:
                raise AgentError("The file server has not joined a directory")
            if not os.path.isdir(it["path"]):
                must(["btrfs", "subvolume", "create", it["path"]], 60, "creating the share")
            os.chmod(it["path"], 0o777)
            os.makedirs("%s/%s" % (SNAPDIR, name), exist_ok=True)
            q = it.get("quotaBytes")
            must(["btrfs", "qgroup", "limit", str(int(q)) if q else "none", it["path"]], 60, "setting the quota")
            apply_share_root(it, directory)  # a share is exported only once its root permissions are in place
            active.append(it)
            results[name] = None
        except AgentError as e:
            results[name] = str(e)
            log("share %s: %s" % (name, e))
    write_state_conf(d, directory, active)
    removed = []
    for name in remove:
        if not NAME_RE.match(name):
            continue
        path = "%s/%s" % (SHARES, name)
        if os.path.isdir(path):
            run(["smbcontrol", "smbd", "close-share", name], 20)
            for s in sorted(os.listdir("%s/%s" % (SNAPDIR, name))) if os.path.isdir("%s/%s" % (SNAPDIR, name)) else []:
                run(["btrfs", "subvolume", "delete", "%s/%s/%s" % (SNAPDIR, name, s)], 60)
            shutil.rmtree("%s/%s" % (SNAPDIR, name), ignore_errors=True)
            must(["btrfs", "subvolume", "delete", path], 120, "removing the share")
        try:
            os.remove("%s/shares/%s.json" % (STATE, name))
        except OSError:
            pass
        removed.append(name)
    write_json(STATE + "/share-errors.json", {k: v for k, v in results.items() if v})
    return active, results, removed


def existing_items(d):
    """Shares of the desired state that exist on disk and have their root permissions (used when only the directory settings change)."""
    errors = read_json(STATE + "/share-errors.json", {})
    out = []
    for it in ((d.get("shares") or {}).get("items") or []):
        n = it.get("name", "")
        if NAME_RE.match(n) and n not in errors and os.path.isdir("%s/%s" % (SHARES, n)):
            out.append(dict(it, path="%s/%s" % (SHARES, n)))
    return out


def write_state_conf(d, directory, active):
    hostname = (d.get("identity") or {}).get("hostname") or run(["hostname"], 10)[1].strip()
    conf = render_smb_conf(hostname, directory, active, d.get("snapshots") or {}, DFREE_PATH)
    changed = write_file(SMB_CONF, conf)
    if changed:
        rc, out, err = run(["testparm", "-s", SMB_CONF], 30)
        if rc != 0:
            raise AgentError("The generated smb.conf is invalid: %s" % err.strip()[-300:])
    joined = "security = ADS" in conf
    if joined:
        svc_on("smbd", "winbind")
        if changed:
            run(["smbcontrol", "all", "reload-config"], 20)
    else:
        svc_off("smbd", "winbind")
    return changed


# ---------------------------------------------------------------- commands

def cmd_version(_):
    print(AGENT_VERSION)


def ensure_helpers():
    """The dfree wrapper and the one sudoers rule that lets Samba's unprivileged smbd read the quota (idempotent; bootstrap and every apply)."""
    write_file(DFREE_PATH, '#!/bin/sh\nexec /usr/bin/sudo -n %s dfree "$@"\n' % AGENT_PATH, 0o755)
    if write_file("/etc/sudoers.d/fsagent-dfree", "ALL ALL=(root) NOPASSWD: %s dfree *\n" % AGENT_PATH, 0o440):
        must(["visudo", "-cf", "/etc/sudoers.d/fsagent-dfree"], 20, "sudoers")


def cmd_bootstrap(_):
    for p in (STATE, STATE + "/shares", "/etc/chrony/conf.d", "/etc/sudoers.d", "/etc/systemd/network"):
        os.makedirs(p, exist_ok=True)
    os.chmod(STATE, 0o700)
    write_file("/etc/tmpfiles.d/fsagent.conf", "d /run/fsagent 0700 root root -\n")
    run(["systemd-tmpfiles", "--create", "/etc/tmpfiles.d/fsagent.conf"], 30)
    link = "/usr/local/sbin/fileshare-agent"
    if os.path.realpath(link) != os.path.realpath(AGENT_PATH):
        try:
            os.remove(link)
        except OSError:
            pass
        os.symlink(AGENT_PATH, link)
    ensure_helpers()
    if "masked" not in run(["systemctl", "is-enabled", "nmbd"], 20)[1]:
        run(["systemctl", "mask", "--now", "nmbd"], 30)
    svc_on("systemd-networkd", "systemd-resolved", "chrony")
    changes = ensure_data_disk()
    print(json.dumps({"version": AGENT_VERSION, "changes": changes}))


def cmd_apply(args):
    d = read_json(args[0])
    if d is None:
        raise AgentError("Cannot read the desired state %s" % args[0])
    changes = []
    write_json(STATE + "/desired.json", d)
    log("apply: start")
    ensure_helpers()
    log("apply: network")
    changes += apply_network(d)
    log("apply: disk")
    changes += ensure_data_disk()
    log("apply: directory")
    directory = dict(load_directory())
    want = d.get("directory") or {}
    if want.get("realm"):
        directory["realm"] = want["realm"]
        directory["adminGroup"] = want.get("adminGroup") or ""
        if want.get("netbiosDomain") and not directory.get("netbios"):
            directory["netbios"] = want["netbiosDomain"]
        pin_dcs(directory.get("dcNames") or {})
        extra = dc_extra_addrs(directory.get("dcNames") or {}, directory.get("dcs") or [])
        if extra or "dcExtra" not in directory:  # keep the last answer when the controllers do not answer now
            directory["dcExtra"] = extra
            if directory.get("netbios"):
                write_json(STATE + "/directory.json", directory)
    else:
        directory = {}
    log("apply: firewall")
    changes += apply_firewall(d, directory.get("dcExtra") or [])
    log("apply: shares")
    active, results, removed = apply_shares(d, directory)
    log("apply: done")
    print(json.dumps({"ok": True, "version": AGENT_VERSION, "changes": changes, "shares": {k: (v or "ok") for k, v in results.items()},
                      "removed": removed}))


def dc_list(d):
    dcs = listify((d.get("directory") or {}).get("dcs")) or listify((d.get("network") or {}).get("dns"))
    return dcs


def lookup_dc(dc):
    rc, out, err = run(["net", "ads", "lookup", "-S", dc], 40)
    if rc != 0:
        return None
    info = {}
    for line in out.splitlines():
        k, _, v = line.partition(":")
        info[k.strip()] = v.strip()
    return {"netbios": info.get("Pre-Win2k Domain"), "dcname": info.get("Domain Controller"), "site": info.get("Server Site Name")}


def check(name, ok, detail, target=None):
    c = {"name": name, "ok": bool(ok), "detail": detail}
    if target:
        c["target"] = target
    return c


def ldap_time(dc):
    rc, out, _ = run(["ldapsearch", "-x", "-LLL", "-o", "nettimeout=5", "-H", "ldap://%s" % dc, "-s", "base", "-b", "", "currentTime"], 15)
    m = re.search(r"currentTime: (\d{14})", out)
    if rc != 0 or not m:
        return None
    return time.mktime(time.strptime(m.group(1), "%Y%m%d%H%M%S")) - time.timezone


def cmd_preflight(args):
    req = read_json(args[0], {})
    realm, dcs, ports = req.get("realm", ""), listify(req.get("dcs")), req.get("ports") or [53, 88, 389, 445, 464, 3268]
    checks = []
    if not dcs:
        checks.append(check("dns.srv", False, "No domain controller address was given"))
    else:
        rc, out, _ = run(["dig", "+short", "+time=3", "+tries=1", "SRV", "_ldap._tcp.dc._msdcs.%s" % realm, "@%s" % dcs[0]], 15)
        checks.append(check("dns.srv", rc == 0 and out.strip() != "", "found %d record(s)" % len(out.strip().split("\n")) if out.strip() else
                            "No SRV record answered at %s" % dcs[0], dcs[0]))
    res = tcp_many([(dc, p) for dc in dcs for p in ports])
    for dc in dcs:
        for p in ports:
            ok = res[(dc, p)]
            checks.append(check("tcp.%s" % p, ok, "open" if ok else "no answer", dc))
    for dc in dcs[:1]:
        t = ldap_time(dc)
        checks.append(check("time.skew", t is not None and abs(t - time.time()) < 300,
                            "unknown (no LDAP answer)" if t is None else "%+.0f s against %s" % (t - time.time(), dc), dc))
        info = lookup_dc(dc)
        checks.append(check("ldap.ping", info is not None and bool(info.get("netbios")), ("domain %s, controller %s" % (info["netbios"], info["dcname"]))
                            if info else "The domain controller did not answer a locator ping", dc))
    if req.get("joined"):
        rc, out, err = run(["net", "ads", "testjoin"], 40)
        checks.append(check("join.secure_channel", rc == 0, (out or err).strip()[:200]))
    print(json.dumps({"checks": checks}))


def cmd_join(args):
    o = parse_opts(args, {"--realm", "--user", "--secret-file", "--ou", "--admin-group"})
    realm = o["--realm"].lower()
    desired = read_json(STATE + "/desired.json", {})
    dcs = dc_list(desired)
    if not dcs:
        raise AgentError("No domain controller address is known (set the DNS servers of the file server)")
    ports = tcp_many([(dc, p) for dc in dcs for p in (88, 389, 445)])
    usable = [dc for dc in dcs if all(ports[(dc, p)] for p in (88, 389, 445))]
    if not usable:
        raise AgentError("No domain controller answers on TCP 88, 389 and 445")
    info, names = None, {}
    for dc in usable:
        i = lookup_dc(dc)
        if i and i["netbios"]:
            info = info or i
            names[dc] = i["dcname"]
    if not info or not info["netbios"]:
        raise AgentError("The domain controller did not answer a locator ping")
    pin_dcs(names)
    extra = dc_extra_addrs(names, usable)
    apply_firewall(desired, extra)
    host = (desired.get("identity") or {}).get("hostname") or run(["hostname"], 10)[1].strip()
    directory = {"realm": realm, "netbios": info["netbios"], "ou": dn_to_ou_path(o.get("--ou")), "adminGroup": o.get("--admin-group", ""),
                 "dcs": usable, "dcNames": names, "dcExtra": extra}
    write_krb5(realm, usable)
    # Samba's join walks the DNS answers for the controller in order; a controller with an address this network cannot reach (seen in S1,
    # a second NIC on another VLAN) hangs it for minutes. `password server` limits the walk to the addresses the customer gave us; it is
    # taken out again after the join (it does not belong with security = ADS in the long run).
    write_state_conf(desired, dict(directory, passwordServer=usable), [])
    user = o["--user"]
    secret = read_secret(o["--secret-file"])
    os.makedirs(RUN, mode=0o700, exist_ok=True)
    fd, auth = tempfile.mkstemp(dir=RUN)
    try:
        with os.fdopen(fd, "w") as f:
            f.write("username = %s\npassword = %s\n" % (user, secret))
        argv = ["net", "ads", "join", "-S", usable[0], "-A", auth]
        if directory["ou"]:
            argv.append("createcomputer=%s" % directory["ou"])
        rc, out, err = run(argv, 240)
        if rc != 0:
            msg = (err or out).strip()
            msg = msg.replace(secret, "***") if secret else msg
            raise AgentError("The join failed: %s" % msg[-300:])
    finally:
        os.remove(auth)
    write_json(STATE + "/directory.json", directory)
    svc_on("winbind", "smbd")
    run(["systemctl", "restart", "winbind"], 60)
    rc, out, err = run(["net", "ads", "testjoin"], 60)
    if rc != 0:
        raise AgentError("Joined, but the secure channel check failed: %s" % (out or err).strip()[:200])
    run(["net", "ads", "dns", "register", "-P"], 60)  # best effort: the DNS record of the gateway
    write_state_conf(desired, directory, existing_items(desired))
    fqdn = "%s.%s" % (host, realm)
    log("joined %s as %s" % (realm, host))
    print(json.dumps({"netbiosDomain": info["netbios"], "fqdn": fqdn, "dc": info["dcname"]}))


def cmd_leave(args):
    req = read_json(args[0], {})
    removed, warning = False, None
    user = req.get("username")
    if user:
        os.makedirs(RUN, mode=0o700, exist_ok=True)
        fd, auth = tempfile.mkstemp(dir=RUN)
        try:
            secret = read_secret(RUN + "/leave.secret")
            with os.fdopen(fd, "w") as f:
                f.write("username = %s\npassword = %s\n" % (user, secret))
            rc, out, err = run(["net", "ads", "leave", "-A", auth], 120)
            removed = rc == 0
            if not removed:
                msg = (err or out).strip()
                warning = "The computer object could not be removed: %s" % (msg.replace(secret, "***") if secret else msg)[-200:]
        finally:
            os.remove(auth)
    else:
        warning = "Left locally only; the computer object stays in the directory"
    svc_off("smbd", "winbind")
    for p in ("/var/lib/samba/private/secrets.tdb", "/etc/krb5.keytab", STATE + "/directory.json"):
        try:
            os.remove(p)
        except OSError:
            pass
    run(["net", "cache", "flush"], 20)
    desired = read_json(STATE + "/desired.json", {})
    write_state_conf(desired, {}, [])
    print(json.dumps({"computerObjectRemoved": removed, "warning": warning}))


def parse_opts(args, known):
    o, i = {}, 0
    while i < len(args):
        if args[i] not in known or i + 1 >= len(args):
            raise AgentError("Unknown or incomplete option %s" % args[i])
        v = args[i + 1]
        # core sends non-ASCII values as b64:<base64 of UTF-8> (guest-agent argv is kept ASCII)
        o[args[i]] = base64.b64decode(v[4:]).decode("utf-8") if v.startswith("b64:") else v
        i += 2
    for k in known:
        if k in ("--ou", "--admin-group", "--path"):
            continue
        if k not in o:
            raise AgentError("Missing option %s" % k)
    return o


# ---------------------------------------------------------------- snapshots

def share_names():
    names = []
    for item in ((read_json(STATE + "/desired.json", {}).get("shares") or {}).get("items") or []):
        n = item.get("name", "")
        if NAME_RE.match(n) and os.path.isdir("%s/%s" % (SHARES, n)):
            names.append(n)
    return names


def cmd_snapshot(args):
    if not args:
        raise AgentError("snapshot needs create, delete or restore")
    action, rest = args[0], args[1:]
    if action == "create":
        token = parse_opts(rest, {"--token"})["--token"]
        check_token(token)
        made = []
        try:
            for n in share_names():
                dest = "%s/%s/%s" % (SNAPDIR, n, token)
                os.makedirs("%s/%s" % (SNAPDIR, n), exist_ok=True)
                if not os.path.isdir(dest):
                    must(["btrfs", "subvolume", "snapshot", "-r", "%s/%s" % (SHARES, n), dest], 120, "snapshot of %s" % n)
                    made.append(n)
        except AgentError:
            for n in made:  # all shares or none under one token
                run(["btrfs", "subvolume", "delete", "%s/%s/%s" % (SNAPDIR, n, token)], 60)
            raise
        print(json.dumps({"token": token, "shares": share_names()}))
    elif action == "delete":
        token = parse_opts(rest, {"--token"})["--token"]
        check_token(token)
        gone = []
        for n in sorted(os.listdir(SNAPDIR)) if os.path.isdir(SNAPDIR) else []:
            p = "%s/%s/%s" % (SNAPDIR, n, token)
            if os.path.isdir(p):
                must(["btrfs", "subvolume", "delete", p], 60, "deleting a snapshot")
                gone.append(n)
        print(json.dumps({"token": token, "deleted": gone}))
    elif action == "restore":
        o = parse_opts(rest, {"--share", "--token", "--dest", "--path"})
        share, token, dest = o["--share"], o["--token"], o["--dest"]
        check_token(token)
        if not NAME_RE.match(share) or not DEST_RE.match(dest):
            raise AgentError("Invalid share or destination name")
        src_root = os.path.realpath("%s/%s/%s" % (SNAPDIR, share, token))
        if not os.path.isdir(src_root):
            raise AgentError("The snapshot %s of %s does not exist" % (token, share))
        rel = safe_relpath(o.get("--path"))
        src = os.path.realpath(os.path.join(src_root, rel))
        if src != src_root and not src.startswith(src_root + "/"):
            raise AgentError("The path must stay inside the share")
        if not os.path.exists(src):
            raise AgentError("The path %s is not in the snapshot" % (rel or "/"))
        target = "%s/%s/%s" % (SHARES, share, dest)
        if os.path.exists(target):
            raise AgentError("%s already exists in the share" % dest)
        rc, cur, _ = run(["samba-tool", "ntacl", "get", "%s/%s" % (SHARES, share), "--as-sddl"], 60)
        if rc != 0 or not cur.strip():
            raise AgentError("Cannot read the permissions of %s" % share)
        os.makedirs(target)
        try:  # the Restored folder inherits the share root's permissions, as if made in Explorer
            os.chmod(target, 0o777)  # as the share root: the NT ACL decides; a 0755 folder refuses the users' writes in the kernel (lab)
            must(["samba-tool", "ntacl", "set", inherited_sddl(cur.strip()), target], 60, "setting the folder permissions")
        except AgentError:
            os.rmdir(target)
            raise
        if rel:  # one folder or file: it keeps its name inside the Restored folder
            must(["cp", "-a", "--reflink=auto", "--", src, target + "/"], 86400, "copying the path")
        else:  # the whole share
            for entry in os.listdir(src):
                must(["cp", "-a", "--reflink=auto", "--", os.path.join(src, entry), target + "/"], 86400, "copying %s" % entry)
        files = size = 0
        for r, _, fs in os.walk(target):
            for f in fs:
                files += 1
                try:
                    size += os.lstat(os.path.join(r, f)).st_size
                except OSError:
                    pass
        print(json.dumps({"folder": dest, "files": files, "bytes": size}))
    else:
        raise AgentError("Unknown snapshot action %s" % action)


def check_token(token):
    if not TOKEN_RE.match(token):
        raise AgentError("Invalid snapshot token")


# ---------------------------------------------------------------- status

def directory_status(desired):
    d = load_directory()
    if not d.get("netbios"):
        return {"state": "not_joined"}
    dcs = d.get("dcs") or dc_list(desired)
    ports = (88, 389)
    res = tcp_many([(dc, p) for dc in dcs for p in ports])
    reach = [{"addr": dc, "reachable": all(res[(dc, p)] for p in ports)} for dc in dcs]
    up = [r for r in reach if r["reachable"]]
    out = {"realm": d.get("realm"), "netbios": d.get("netbios"), "dcs": reach}
    if not up:
        out["state"] = "unreachable"
        return out
    rc, o, e = run(["net", "ads", "testjoin"], 25)
    out["secureChannel"] = rc == 0
    out["state"] = "joined" if (rc == 0 and len(up) == len(reach)) else "degraded"
    return out


def cmd_status(_):
    desired = read_json(STATE + "/desired.json", {})
    out = {"agent": {"version": AGENT_VERSION}, "time": int(time.time()), "services": {}}
    for s in ("smbd", "winbind", "chrony", "qemu-guest-agent"):
        out["services"][s] = service_active(s)
    storage = {"mounted": run(["findmnt", "-n", SHARES], 20)[0] == 0}
    if storage["mounted"]:
        st = os.statvfs(SHARES)
        storage["capacityBytes"] = st.f_blocks * st.f_frsize
        storage["usedBytes"] = (st.f_blocks - st.f_bfree) * st.f_frsize
    out["storage"] = storage
    try:
        out["directory"] = directory_status(desired)
    except Exception as e:  # status must always answer
        out["directory"] = {"state": "unknown", "error": str(e)[:200]}
    shares = []
    errors = read_json(STATE + "/share-errors.json", {})
    sv, qg = subvolumes(), qgroups()
    for it in ((desired.get("shares") or {}).get("items") or []):
        n = it.get("name", "")
        e = {"name": n, "state": "ok", "usedBytes": 0, "quotaBytes": it.get("quotaBytes")}
        sid = sv.get(n)
        if n in errors:
            e["state"], e["error"] = "error", errors[n]
        elif sid is None:
            e["state"], e["error"] = "error", "The share has not been created yet"
        if sid is not None and sid in qg:
            e["usedBytes"] = qg[sid][0]
            if qg[sid][1]:
                e["quotaBytes"] = qg[sid][1]
        e["snapshots"] = len(os.listdir("%s/%s" % (SNAPDIR, n))) if os.path.isdir("%s/%s" % (SNAPDIR, n)) else 0
        shares.append(e)
    out["shares"] = shares
    rc, so, _ = run(["smbstatus", "-b", "-n"], 20)
    out["smb_sessions"] = len([ln for ln in so.splitlines() if re.match(r"^\d+\s", ln)]) if rc == 0 else 0
    joined = out["directory"]["state"] != "not_joined"
    if (joined and not out["services"]["smbd"]) or not storage["mounted"]:
        out["health"] = "down"
    elif out["directory"]["state"] in ("degraded", "unreachable", "unknown") or not out["services"]["chrony"]:
        out["health"] = "degraded"
    else:
        out["health"] = "ok"
    print(json.dumps(out))


COMMANDS = {"version": cmd_version, "bootstrap": cmd_bootstrap, "apply": cmd_apply, "status": cmd_status, "join": cmd_join, "leave": cmd_leave,
            "preflight": cmd_preflight, "snapshot": cmd_snapshot, "dfree": cmd_dfree}


def main(argv):
    if len(argv) < 2 or argv[1] not in COMMANDS:
        sys.stderr.write("usage: fsagent %s\n" % "|".join(sorted(COMMANDS)))
        return 2
    try:
        COMMANDS[argv[1]](argv[2:])
        return 0
    except AgentError as e:
        log("%s: %s" % (argv[1], e))
        sys.stderr.write("%s\n" % e)
        return 1
    except Exception as e:  # never leave a traceback with a path of a secret file in a job result
        log("%s crashed: %s" % (argv[1], type(e).__name__))
        sys.stderr.write("fsagent %s failed: %s\n" % (argv[1], type(e).__name__))
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
