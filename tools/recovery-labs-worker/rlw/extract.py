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
"""Offline file proof (DESIGN 7.3): open the restored VM's disk read-only, mount its filesystems read-only, read the named files, tear it all down.

RBD disks are snapshotted and cloned (`rl-<run>-<vm>-ev`) and the clone is opened with qemu-nbd --read-only. A qcow2 file (an Instant Recovery disk,
Q7) is opened directly with qemu-nbd -r -U; if qemu-nbd cannot (a backing file on vPower NFS that this host cannot reach) the files come back with the
reason and the plugin falls back to the guest agent. Nothing from the guest is executed, and a path that resolves outside a mount is refused.
"""
import base64
import hashlib
import os
import re
import stat
import time

from .journal import Journal, stale_ids
from .system import CommandFailed

HEAD = 4096
ID_RE = re.compile(r"^rl-[A-Za-z0-9._-]{1,100}$")
RBD_RE = re.compile(r"^rbd:([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)$")
WIN_RE = re.compile(r"^[A-Za-z]:[\\/]")


class Refused(Exception):
    pass


def check_id(ident):
    if not isinstance(ident, str) or not ID_RE.match(ident):
        raise Refused("the id must look like rl-<run>-<vm>-ev")
    return ident


def check_disks(disks, cfg):
    if not isinstance(disks, list) or not disks or len(disks) > 16:
        raise Refused("disks must be a list of one to sixteen entries")
    out = []
    for d in disks:
        if not isinstance(d, str):
            raise Refused("a disk is a string")
        if RBD_RE.match(d):
            out.append(d)
        elif d.startswith("file:"):
            path = os.path.normpath(d[5:])
            if not path.startswith("/") or ".." in d[5:].split("/") or not any(path.startswith(r) for r in cfg["file_roots"]):
                raise Refused("that file is outside the roots this worker may open")
            if not (path.endswith(".qcow2") or path.endswith(".raw") or path.endswith(".img")):
                raise Refused("refusing to guess the image format of " + os.path.basename(path))
            out.append("file:" + path)
        else:
            raise Refused("a disk is rbd:<pool>/<image> or file:<path>")
    return out


def split_path(path):
    """The directory names of a guest path, without a drive letter. Both separators are accepted, so a Windows path works on any filesystem."""
    if not isinstance(path, str) or not path or "\0" in path:
        raise Refused("bad path")
    rest = path[2:] if WIN_RE.match(path) else path
    parts = [p for p in re.split(r"[\\/]+", rest) if p not in ("", ".")]
    if not parts or ".." in parts:
        raise Refused("a path must name a file and cannot contain ..")
    return parts


def resolve_ci(root, parts):
    """Walk the parts under root, exact name first, then case-insensitively (NTFS is case-insensitive, the mount is not)."""
    cur = root
    for part in parts:
        exact = os.path.join(cur, part)
        if os.path.lexists(exact):
            cur = exact
            continue
        try:
            names = os.listdir(cur)
        except OSError:
            return None
        match = [n for n in names if n.lower() == part.lower()]
        if not match:
            return None
        cur = os.path.join(cur, sorted(match)[0])
    return cur


def _fs_options(fstype):
    base = "ro,nodev,nosuid,noexec"
    if fstype == "ntfs":
        return [("ntfs3", base), ("ntfs-3g", base)], None
    if fstype in ("ext2", "ext3", "ext4"):
        return [(fstype, base + ",noload")], None
    if fstype == "xfs":
        return [("xfs", base + ",norecovery,nouuid")], None
    if fstype in ("btrfs", "vfat", "exfat"):
        return [(fstype, base)], None
    if fstype == "crypto_BitLocker":
        return None, "BitLocker encrypted volume"
    if fstype == "LVM2_member":
        return None, "LVM volume (not supported by this worker)"
    if fstype in ("refs", "ReFS"):
        return None, "ReFS volume (not supported on Linux)"
    if fstype in ("", None):
        return None, "no recognisable filesystem"
    return None, "unsupported filesystem " + fstype


class Extraction(object):
    def __init__(self, system, cfg, ident):
        self.system = system
        self.cfg = cfg
        self.ident = ident
        self.journal = Journal(cfg["state_dir"], ident)
        self.mounts = []
        self.skipped = []
        self.notes = []
        self.method = None
        self.rbd_disks = 0

    # ---------------------------------------------------------------- attach

    def attach(self, disk):
        s = self.system
        if disk.startswith("rbd:"):
            pool, image = RBD_RE.match(disk).groups()
            snap = pool + "/" + image + "@" + self.ident
            self.rbd_disks += 1
            clone = pool + "/" + self.ident + ("" if self.rbd_disks == 1 else "-d%d" % self.rbd_disks)
            i = self.journal.intend("rbd_snap", snap)
            s.rbd(["snap", "create", snap])
            self.journal.created_(i)
            i = self.journal.intend("rbd_clone", clone)
            s.rbd(["clone", "--rbd-default-clone-format", "2", snap, clone])
            self.journal.created_(i)
            source = ["-f", "raw", "rbd:%s:id=%s:conf=%s" % (clone, self.cfg["ceph_id"], self.cfg["ceph_conf"])]
            method = "offline-rbd"
            flags = ["--read-only"]
        else:
            path = disk[5:]
            fmt = "qcow2" if path.endswith(".qcow2") else "raw"
            source = ["-f", fmt, path]
            method = "offline-qcow2"
            flags = ["--read-only", "--force-share"]
        dev = s.pick_nbd()
        try:
            i = self.journal.intend("nbd", dev)
            s.run(["qemu-nbd"] + flags + ["--connect", dev] + source)
            self.journal.created_(i)
        finally:
            s.release_nbd_lock()
        self.method = self.method or method
        # the kernel reads the partition table a moment after the connect: wait until a filesystem shows, up to 10 s
        parts = []
        for _ in range(20):
            parts = s.partitions(dev)
            if any(fstype for _, fstype in parts):
                return parts
            s.sleep(0.5)
        return parts

    def mount_all(self, parts):
        s = self.system
        for path, fstype in parts:
            options, reason = _fs_options(fstype)
            if options is None:
                self.skipped.append(reason)
                continue
            mnt = os.path.join(self.cfg["run_dir"], self.ident, str(len(self.mounts) + len(self.skipped)))
            os.makedirs(mnt, exist_ok=True)
            i = self.journal.intend("mount", mnt)
            done = False
            for fs, opts in options:
                try:
                    s.run(["mount", "-t", fs, "-o", opts, path, mnt])
                    done = True
                    break
                except CommandFailed as e:
                    self.notes.append("mount of %s as %s: %s" % (os.path.basename(path), fs, e))
            if done:
                self.journal.created_(i)
                self.mounts.append((mnt, fstype))
            else:
                self.skipped.append("%s volume could not be mounted read-only" % fstype)

    # ---------------------------------------------------------------- read

    def read(self, spec, max_content):
        try:
            parts = split_path(spec["path"])
        except Refused as e:
            return {"index": spec["index"], "ok": False, "error": str(e)}
        for mnt, _ in self.mounts:
            found = resolve_ci(mnt, parts)
            if found is None:
                continue
            real = os.path.realpath(found)
            if not (real == os.path.realpath(mnt) or real.startswith(os.path.realpath(mnt) + os.sep)):
                return {"index": spec["index"], "ok": False, "error": "the path leads outside the volume (a symlink) and was not followed"}
            try:
                st = os.stat(real)
                if not stat.S_ISREG(st.st_mode):
                    return {"index": spec["index"], "ok": False, "error": "not a regular file"}
                return self._read_regular(spec, real, st, max_content)
            except OSError as e:
                return {"index": spec["index"], "ok": False, "error": "could not read the file: %s" % e.strerror}
        if self.skipped and not self.mounts:
            return {"index": spec["index"], "ok": False, "unavailable": "; ".join(sorted(set(self.skipped)))}
        why = "not found in any mounted filesystem"
        if self.skipped:
            return {"index": spec["index"], "ok": False, "unavailable": why + " (skipped: " + "; ".join(sorted(set(self.skipped))) + ")"}
        return {"index": spec["index"], "ok": False, "error": why}

    def _read_regular(self, spec, real, st, max_content):
        if st.st_size > self.cfg["hash_limit_bytes"]:
            return {"index": spec["index"], "ok": False, "error": "the file is larger than the hash limit"}
        h = hashlib.sha256()
        head = b""
        keep = bool(spec.get("keep_content")) and st.st_size <= max_content
        content = bytearray() if keep else None
        with open(real, "rb") as f:
            while True:
                chunk = f.read(1 << 20)
                if not chunk:
                    break
                if len(head) < HEAD:
                    head += chunk[:HEAD - len(head)]
                if keep:
                    content += chunk
                h.update(chunk)
        out = {"index": spec["index"], "ok": True, "size": st.st_size, "sha256": h.hexdigest(),
               "mtime": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(st.st_mtime)), "head_b64": base64.b64encode(head).decode("ascii")}
        if keep:
            out["content_b64"] = base64.b64encode(bytes(content)).decode("ascii")
        elif spec.get("keep_content"):
            out["content_truncated"] = True
        return out


def teardown(system, journal):
    """Walk the journal backwards; a step is deleted only when the delete reads back as gone. Returns what is left, as ["kind:ref", ...]."""
    remaining = []
    for step in reversed(journal.open_steps()):
        kind, ref = step["kind"], step["ref"]
        try:
            if kind == "mount":
                if system.is_mounted(ref):
                    system.run(["umount", ref], check=False)
                gone = not system.is_mounted(ref)
                if gone:
                    try:
                        os.rmdir(ref)
                    except OSError:
                        pass
            elif kind == "nbd":
                if system.is_connected(ref):
                    system.run(["qemu-nbd", "--disconnect", ref], check=False)
                for _ in range(50):  # the kernel drops /sys/block/nbdN/pid 100-200 ms after the disconnect returns
                    if not system.is_connected(ref):
                        break
                    system.sleep(0.1)
                gone = not system.is_connected(ref)
            elif kind == "rbd_clone":
                if system.rbd_exists(ref):
                    system.rbd(["rm", ref], check=False)
                gone = not system.rbd_exists(ref)
            elif kind == "rbd_snap":
                image, snap = ref.split("@", 1)
                if system.rbd_snap_exists(image, snap):
                    system.rbd(["snap", "rm", ref], check=False)
                gone = not system.rbd_snap_exists(image, snap)
            else:
                gone = False
        except CommandFailed:
            gone = False
        if gone:
            journal.mark_deleted(step)
        else:
            remaining.append("%s:%s" % (kind, ref))
    journal.finish()
    return remaining


def cleanup_stale(system, cfg):
    for ident in stale_ids(cfg["state_dir"], cfg["stale_seconds"]):
        teardown(system, Journal(cfg["state_dir"], ident))


def run_extract(req, system, cfg):
    ident = check_id(req.get("id"))
    disks = check_disks(req.get("disks"), cfg)
    specs = req.get("files")
    if not isinstance(specs, list) or not specs or len(specs) > 64:
        raise Refused("files must be a list of one to sixty-four entries")
    for spec in specs:
        if not isinstance(spec, dict) or not isinstance(spec.get("index"), int) or not isinstance(spec.get("path"), str):
            raise Refused("a file spec needs an integer index and a path")
        split_path(spec["path"])  # refuse a bad path before anything is attached
    max_content = min(int(req.get("max_content", 16 * 1024 * 1024)), 16 * 1024 * 1024)
    cleanup_stale(system, cfg)
    ex = Extraction(system, cfg, ident)
    attach_errors = []
    try:
        for disk in disks:
            try:
                ex.mount_all(ex.attach(disk))
            except CommandFailed as e:
                attach_errors.append(str(e))
        if not ex.mounts and attach_errors:
            files = [{"index": s["index"], "ok": False, "error": "the disk could not be opened read-only: " + attach_errors[0]} for s in specs]
        else:
            files = [ex.read(s, max_content) for s in specs]
    finally:
        remaining = teardown(system, ex.journal)
    return {"method": ex.method, "files": files, "remaining": remaining, "notes": (ex.notes + attach_errors)[:20]}


def run_cleanup(req, system, cfg):
    ident = check_id(req.get("id"))
    remaining = teardown(system, Journal(cfg["state_dir"], ident))
    clone = req.get("clone")
    if clone:
        m = re.match(r"^([A-Za-z0-9._-]+)/(" + re.escape(ident) + r")$", clone)
        if not m:
            raise Refused("a clone to clean up must be <pool>/<id>")
        parent = system.rbd_parent(clone)
        if system.rbd_exists(clone):
            system.rbd(["rm", clone], check=False)
        if system.rbd_exists(clone):
            remaining.append("rbd_clone:" + clone)
        elif parent and parent[1] == ident and system.rbd_snap_exists(parent[0], ident):
            system.rbd(["snap", "rm", parent[0] + "@" + ident], check=False)
            if system.rbd_snap_exists(parent[0], ident):
                remaining.append("rbd_snap:%s@%s" % (parent[0], ident))
    return {"remaining": remaining}
