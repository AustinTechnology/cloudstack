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
"""Unit tests of the pure parts of the in-guest agent (no guest needed): python3 -m unittest discover -s src/test/python"""
import importlib.util
import os
import sys
import unittest

sys.dont_write_bytecode = True

HERE = os.path.dirname(os.path.abspath(__file__))
PATH = os.path.join(HERE, "..", "..", "main", "resources", "org", "apache", "cloudstack", "storage", "sharedfs", "smb", "samba", "fsagent.py")
spec = importlib.util.spec_from_file_location("fsagent", PATH)
fa = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fa)

DOM = "S-1-5-21-1-2-3"


class AgentTest(unittest.TestCase):
    def test_ou_dn_becomes_the_createcomputer_path(self):
        self.assertEqual("IT/Servers", fa.dn_to_ou_path("OU=Servers,OU=IT,DC=corp,DC=example,DC=com"))
        self.assertEqual("IT/Servers", fa.dn_to_ou_path("IT/Servers"))
        self.assertEqual("", fa.dn_to_ou_path(""))
        with self.assertRaises(fa.AgentError):
            fa.dn_to_ou_path("CN=Computers,DC=corp,DC=example")

    def test_netbios_name(self):
        self.assertEqual("FS-ACME1", fa.netbios_name("fs-acme1.corp.example"))
        self.assertEqual("ABCDEFGHIJKLMNO", fa.netbios_name("abcdefghijklmnopqrstuvwxyz"))

    def test_netmask(self):
        self.assertEqual(24, fa.netmask_prefix("255.255.255.0"))
        self.assertEqual(22, fa.netmask_prefix("255.255.252.0"))
        self.assertEqual(20, fa.netmask_prefix("20"))

    def test_merge_adds_missing_aces_and_never_strips(self):
        cur = "O:BAG:DUD:PAI(D;;0x100116;;;S-1-5-21-1-2-3-1110)(A;OICI;FA;;;BA)(A;OICI;0x1200a9;;;DU)"
        out = fa.merge_sddl(cur, ["(A;OICI;FA;;;BA)", "(A;OICI;0x1200a9;;;DU)", "(A;OICI;0x1301bf;;;S-1-5-21-1-2-3-1113)"])
        self.assertEqual(cur + "(A;OICI;0x1301bf;;;S-1-5-21-1-2-3-1113)", out)
        self.assertEqual(out, fa.merge_sddl(out, ["(A;OICI;0x1301bf;;;S-1-5-21-1-2-3-1113)"]))

    def test_acl_aces_one_per_trustee_and_mask(self):
        aces = fa.acl_aces({"fullcontrol": ["S-1-5-21-1-2-3-1112"], "change": ["S-1-5-21-1-2-3-1113"], "read": ["DU"]}, "S-1-5-21-1-2-3-1112")
        self.assertEqual(1, aces.count("(A;OICI;FA;;;S-1-5-21-1-2-3-1112)"))
        self.assertIn("(A;OICI;0x1301bf;;;S-1-5-21-1-2-3-1113)", aces)
        self.assertIn("(A;OICI;0x1200a9;;;DU)", aces)
        self.assertEqual(["(A;OICI;FA;;;BA)", "(A;OICI;FA;;;SY)", "(A;OICIIO;FA;;;CO)"], aces[:3])
        self.assertEqual([], fa.acl_aces({}, None, base=False))

    def test_well_known_groups_use_samba_aliases(self):
        self.assertEqual("DU", fa.sid_alias(DOM + "-513", DOM))
        self.assertEqual("DA", fa.sid_alias(DOM + "-512", DOM))
        self.assertEqual(DOM + "-513", fa.sid_alias(DOM + "-513", "S-1-5-21-9-9-9"))
        self.assertEqual(DOM + "-1113", fa.sid_alias(DOM + "-1113", DOM))

    def test_network_static_and_dhcp(self):
        static = fa.render_network("ens18", {"mode": "static", "address": "10.0.0.5", "netmask": "255.255.255.0", "gateway": "10.0.0.1"}, ["10.0.0.2"], "Corp.Example")
        self.assertIn("Address=10.0.0.5/24", static)
        self.assertIn("Gateway=10.0.0.1", static)
        self.assertIn("DNS=10.0.0.2", static)
        self.assertIn("Domains=corp.example", static)
        dhcp = fa.render_network("ens18", {"mode": "dhcp"}, ["10.0.0.2"], "")
        self.assertIn("DHCP=ipv4", dhcp)
        self.assertIn("UseDNS=no", dhcp)

    def test_firewall_allows_445_only_from_the_given_networks(self):
        nft = fa.render_nft(["10.0.0.0/24", "192.168.1.0/24"], ["10.9.9.9"])
        self.assertIn("policy drop", nft)
        self.assertIn("ip saddr { 10.0.0.0/24, 192.168.1.0/24 } tcp dport 445 accept", nft)
        self.assertIn("ip daddr { 10.9.9.9 } reject", nft)
        self.assertNotIn("dport 22", nft)
        self.assertNotIn("output", fa.render_nft(["10.0.0.0/24"]))

    def test_smb_conf_exports_nothing_before_the_join(self):
        conf = fa.render_smb_conf("fs1", {}, [{"name": "a", "path": "/srv/shares/a"}], {}, "/x")
        self.assertIn("security = user", conf)
        self.assertNotIn("[a]", conf)

    def test_smb_conf_joined_has_the_fixed_settings_and_shadow_copy(self):
        conf = fa.render_smb_conf("fs1", {"realm": "corp.example", "netbios": "CORP"}, [
            {"name": "fin", "path": "/srv/shares/fin", "description": "Fin\nteam", "abe": False}], {"snapdir": "/srv/shares/.snapshots"}, "/usr/local/sbin/fsagent-dfree")
        for line in ("security = ADS", "workgroup = CORP", "realm = CORP.EXAMPLE", "server min protocol = SMB3_00", "server signing = mandatory",
                     "server smb encrypt = desired", "map to guest = never", "idmap config * : backend = autorid", "kerberos method = secrets and keytab",
                     "winbind refresh tickets = yes", "client netlogon ping protocol = ldap", "acl_xattr:ignore system acls = yes"):
            self.assertIn(line, conf)
        self.assertIn("[fin]", conf)
        self.assertIn("comment = Fin team", conf)
        self.assertIn("hide unreadable = no", conf)
        self.assertIn("shadow:snapdir = /srv/shares/.snapshots/fin", conf)
        self.assertIn("shadow:format = @GMT-%Y.%m.%d-%H.%M.%S", conf)
        self.assertIn("dfree command = /usr/local/sbin/fsagent-dfree", conf)
        self.assertNotIn("password server", conf)
        self.assertIn("password server = 10.0.0.2", fa.render_smb_conf("fs1", {"realm": "c.e", "netbios": "C", "passwordServer": ["10.0.0.2"]}, [], {}, "/x"))

    def test_restored_folder_inherits_the_share_root(self):
        root = "O:BAG:DUD:PAI(A;OICI;FA;;;BA)(A;OICIIO;FA;;;CO)(A;OICI;0x1301bf;;;%s-1113)(A;OI;0x1200a9;;;DU)(A;NP;FA;;;SY)(A;CINP;FA;;;%s-1)" % (DOM, DOM)
        self.assertEqual("O:BAG:DUD:AI(A;OICIID;FA;;;BA)(A;OICIIOID;FA;;;CO)(A;OICIID;0x1301bf;;;%s-1113)(A;OIIOID;0x1200a9;;;DU)(A;ID;FA;;;%s-1)" % (DOM, DOM),
                         fa.inherited_sddl(root))

    def test_restore_sets_the_inherited_acl_before_copying(self):
        import tempfile
        calls = []
        tmp = tempfile.mkdtemp()
        old = (fa.SHARES, fa.SNAPDIR, fa.run, fa.must, fa.check_token)
        try:
            fa.SHARES, fa.SNAPDIR = tmp + "/s", tmp + "/snap"
            os.makedirs(fa.SNAPDIR + "/Finance/t1/a")
            os.makedirs(fa.SHARES + "/Finance")
            fa.run = lambda argv, *a, **k: (calls.append(argv), (0, "O:BAG:DUD:PAI(A;OICI;0x1301bf;;;%s-1113)" % DOM, ""))[1]
            fa.must = lambda argv, *a, **k: calls.append(argv) or ""
            fa.check_token = lambda t: None
            fa.cmd_snapshot(["restore", "--share", "Finance", "--token", "t1", "--dest", "Restored-1"])
        finally:
            fa.SHARES, fa.SNAPDIR, fa.run, fa.must, fa.check_token = old
        self.assertEqual(["samba-tool", "ntacl", "set", "O:BAG:DUD:AI(A;OICIID;0x1301bf;;;%s-1113)" % DOM, tmp + "/s/Finance/Restored-1"], calls[1])
        self.assertEqual("cp", calls[2][0])
        self.assertEqual(0o777, os.stat(tmp + "/s/Finance/Restored-1").st_mode & 0o777)  # like the share root; the NT ACL decides

    def test_restore_paths_stay_inside_the_share(self):
        self.assertEqual("a/b", fa.safe_relpath("/a//b/./"))
        self.assertEqual("a/b", fa.safe_relpath("a\\b"))
        with self.assertRaises(fa.AgentError):
            fa.safe_relpath("a/../../etc")

    def test_tokens_and_names(self):
        self.assertTrue(fa.TOKEN_RE.match(fa.snapshot_token(0)))
        self.assertEqual("@GMT-1970.01.01-00.00.00", fa.snapshot_token(0))
        self.assertFalse(fa.TOKEN_RE.match("@GMT-2026.12.02-04.06.00/../x"))
        self.assertFalse(fa.NAME_RE.match("../etc"))
        self.assertFalse(fa.NAME_RE.match("a b"))
        self.assertTrue(fa.NAME_RE.match("Finance-2026.q1"))

    def test_options(self):
        o = fa.parse_opts(["--realm", "r", "--user", "u", "--secret-file", "/f"], {"--realm", "--user", "--secret-file", "--ou"})
        self.assertEqual("u", o["--user"])
        with self.assertRaises(fa.AgentError):
            fa.parse_opts(["--realm", "r"], {"--realm", "--user"})
        with self.assertRaises(fa.AgentError):
            fa.parse_opts(["--password", "x"], {"--realm"})

    def test_options_decode_b64_values_from_core(self):
        o = fa.parse_opts(["--share", "Finance", "--token", "t", "--dest", "Restored-1", "--path", "b64:Q2Fmw6kvUmVwb3J0cw=="],
                          {"--share", "--token", "--dest", "--path"})
        self.assertEqual("Caf\u00e9/Reports", o["--path"])
        self.assertEqual("Finance", o["--share"])

    def test_the_agent_fits_one_guest_file_write(self):
        self.assertLess(os.path.getsize(PATH), 46080)


if __name__ == "__main__":
    unittest.main()
