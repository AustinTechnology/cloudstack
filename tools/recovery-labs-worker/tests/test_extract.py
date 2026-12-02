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
import hashlib
import json
import os
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from rlw import extract  # noqa: E402
from rlw.journal import Journal  # noqa: E402
from tests.fakes import FakeSystem  # noqa: E402

ID = "rl-42-web01-ev"
HOSTS = b"127.0.0.1 localhost\n"


class ExtractTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="rlw-test-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.cfg = {"state_dir": os.path.join(self.tmp, "state"), "run_dir": os.path.join(self.tmp, "run"), "file_roots": ["/mnt/pve/"],
                    "ceph_id": "recoverylabs", "ceph_conf": "/etc/ceph/ceph.conf", "hash_limit_bytes": 1 << 20, "stale_seconds": 3600}
        os.makedirs(self.cfg["run_dir"])
        self.outside = os.path.join(self.tmp, "outside-secret.txt")
        with open(self.outside, "w") as f:
            f.write("host secret")

    def system(self, **kw):
        parts = {"/dev/nbd0": [("/dev/nbd0p1", "ntfs"), ("/dev/nbd0p2", "ext4")]}
        vols = {"/dev/nbd0p1": {"Windows/System32/drivers/etc/hosts": HOSTS, "Users/a/doc.txt": b"x" * 10000},
                "/dev/nbd0p2": {"etc/os-release": b"ID=debian\n"}}
        parts.update(kw.pop("parts", {}))
        vols.update(kw.pop("volumes", {}))
        return FakeSystem(self.tmp, self.cfg, parts=parts, volumes=vols)

    def req(self, files, disks=None, **extra):
        r = {"id": ID, "disks": disks or ["rbd:rbd-lab/vm-990001-disk-0"], "files": [dict(index=i, **f) for i, f in enumerate(files)]}
        r.update(extra)
        return r

    def test_rbd_clone_is_mounted_read_only_read_and_torn_down(self):
        s = self.system()
        out = extract.run_extract(self.req([{"path": "C:\\windows\\system32\\DRIVERS\\etc\\hosts"}, {"path": "/etc/os-release", "keep_content": True},
                                            {"path": "C:\\Users\\a\\doc.txt"}]), s, self.cfg)
        self.assertEqual(out["method"], "offline-rbd")
        a, b, c = out["files"]
        self.assertTrue(a["ok"], a)
        self.assertEqual((a["size"], a["sha256"]), (len(HOSTS), hashlib.sha256(HOSTS).hexdigest()))
        self.assertEqual(b["content_b64"], "SUQ9ZGViaWFuCg==")
        self.assertEqual(len(__import__("base64").b64decode(c["head_b64"])), 4096)
        self.assertEqual(c["size"], 10000)
        self.assertNotIn("content_b64", c)
        self.assertEqual(out["remaining"], [])
        self.assertEqual((s.nbd, s.mounts, s.images, s.snaps), (set(), {}, set(), set()))
        self.assertFalse(os.path.exists(os.path.join(self.cfg["state_dir"], ID + ".json")))
        flat = [" ".join(c) for c in s.commands]
        self.assertEqual(flat[0], "rbd snap create rbd-lab/vm-990001-disk-0@" + ID)
        self.assertTrue(flat[1].startswith("rbd clone --rbd-default-clone-format 2 rbd-lab/vm-990001-disk-0@" + ID + " rbd-lab/" + ID))
        nbd = [c for c in s.commands if c[0] == "qemu-nbd" and "--connect" in c][0]
        self.assertIn("--read-only", nbd)
        self.assertTrue(any(x.startswith("rbd:rbd-lab/" + ID + ":id=recoverylabs") for x in nbd))
        mounts = [c for c in s.commands if c[0] == "mount"]
        self.assertEqual(mounts[0][2], "ntfs3")
        for m in mounts:
            opts = m[m.index("-o") + 1].split(",")
            self.assertTrue({"ro", "nodev", "nosuid", "noexec"} <= set(opts), m)
        self.assertIn("noload", [x for x in mounts[1][mounts[1].index("-o") + 1].split(",")])

    def test_qcow2_instant_recovery_disk_is_opened_read_only_with_force_share(self):
        s = self.system()
        out = extract.run_extract(self.req([{"path": "/etc/os-release"}], disks=["file:/mnt/pve/veeam-restore/images/990001/vm-990001-disk-0.qcow2"]), s, self.cfg)
        self.assertEqual(out["method"], "offline-qcow2")
        self.assertTrue(out["files"][0]["ok"])
        nbd = [c for c in s.commands if c[0] == "qemu-nbd" and "--connect" in c][0]
        self.assertEqual(nbd[1:3], ["--read-only", "--force-share"])
        self.assertEqual(nbd[nbd.index("-f") + 1], "qcow2")
        self.assertFalse(any(c[0] == "rbd" for c in s.commands), "no clone for a file disk")

    def test_q7_a_disk_qemu_nbd_cannot_open_gives_every_file_a_reason_and_leaves_nothing(self):
        s = self.system()
        s.fail_connect = True
        out = extract.run_extract(self.req([{"path": "/etc/os-release"}], disks=["file:/mnt/pve/veeam-restore/x.qcow2"]), s, self.cfg)
        f = out["files"][0]
        self.assertFalse(f["ok"])
        self.assertIn("could not be opened read-only", f["error"])
        self.assertIn("NFS unreachable", f["error"])
        self.assertEqual(out["remaining"], [])
        self.assertEqual(s.nbd, set())

    def test_bitlocker_and_other_unreadable_volumes_are_unavailable_not_failed(self):
        s = self.system(parts={"/dev/nbd0": [("/dev/nbd0p1", "crypto_BitLocker"), ("/dev/nbd0p2", "ReFS"), ("/dev/nbd0p3", "LVM2_member")]})
        out = extract.run_extract(self.req([{"path": "C:\\Windows\\win.ini"}]), s, self.cfg)
        f = out["files"][0]
        self.assertFalse(f["ok"])
        self.assertIn("BitLocker", f["unavailable"])
        self.assertIn("ReFS", f["unavailable"])
        self.assertIn("LVM", f["unavailable"])
        self.assertEqual(out["remaining"], [])

    def test_ntfs3_failure_falls_back_to_ntfs_3g(self):
        s = self.system()
        s.unmountable.add("ntfs3")
        out = extract.run_extract(self.req([{"path": "C:\\Windows\\System32\\drivers\\etc\\hosts"}]), s, self.cfg)
        self.assertTrue(out["files"][0]["ok"])
        self.assertEqual([c[2] for c in s.commands if c[0] == "mount"][:2], ["ntfs3", "ntfs-3g"])

    def test_a_symlink_that_leaves_the_volume_is_not_followed(self):
        s = self.system(volumes={"/dev/nbd0p2": {"etc/shadow": ("symlink", self.outside), "etc/os-release": b"ID=debian\n"}})
        out = extract.run_extract(self.req([{"path": "/etc/shadow"}]), s, self.cfg)
        f = out["files"][0]
        self.assertFalse(f["ok"])
        self.assertIn("outside the volume", f["error"])
        self.assertNotIn("content_b64", f)
        self.assertNotIn("head_b64", f)

    def test_a_directory_is_not_a_proof(self):
        out = extract.run_extract(self.req([{"path": "/etc"}]), self.system(), self.cfg)
        self.assertIn("not a regular file", out["files"][0]["error"])

    def test_a_file_that_is_nowhere_is_an_error(self):
        out = extract.run_extract(self.req([{"path": "/nope/missing.txt"}]), self.system(), self.cfg)
        self.assertIn("not found", out["files"][0]["error"])

    def test_bad_requests_are_refused_before_anything_runs(self):
        s = self.system()
        bad = [dict(self.req([{"path": "/x"}]), id="not-rl"), dict(self.req([{"path": "/x"}]), id="rl-../x"),
               self.req([{"path": "/x"}], disks=["file:/etc/passwd"]), self.req([{"path": "/x"}], disks=["file:/mnt/pve/../../etc/shadow.qcow2"]),
               self.req([{"path": "/x"}], disks=["file:/mnt/pve/x.vmdk"]), self.req([{"path": "/x"}], disks=["rbd:pool/image;rm"]),
               self.req([{"path": "/a/../../etc/shadow"}]), self.req([{"path": "C:\\..\\x"}]), self.req([])]
        for r in bad:
            try:
                out = extract.run_extract(r, s, self.cfg)
            except extract.Refused:
                continue
            self.assertFalse(out["files"][0]["ok"], r)
        self.assertEqual(s.commands, [], "nothing was run for a refused request")

    def test_a_failed_umount_leaves_the_journal_and_a_later_cleanup_finishes_the_job(self):
        s = self.system()
        s.fail_umount = True
        out = extract.run_extract(self.req([{"path": "/etc/os-release"}]), s, self.cfg)
        self.assertTrue(out["files"][0]["ok"])
        self.assertTrue(any(r.startswith("mount:") for r in out["remaining"]), out["remaining"])
        self.assertTrue(os.path.exists(os.path.join(self.cfg["state_dir"], ID + ".json")))
        s.fail_umount = False
        done = extract.run_cleanup({"id": ID}, s, self.cfg)
        self.assertEqual(done["remaining"], [])
        self.assertEqual((s.nbd, s.mounts, s.images, s.snaps), (set(), {}, set(), set()))
        self.assertFalse(os.path.exists(os.path.join(self.cfg["state_dir"], ID + ".json")))

    def test_cleanup_without_a_journal_removes_a_named_clone_and_its_snapshot(self):
        s = self.system()
        s.images.add("rbd-lab/" + ID)
        s.snaps.add("rbd-lab/vm-1@" + ID)
        s.parents["rbd-lab/" + ID] = "rbd-lab/vm-1@" + ID
        out = extract.run_cleanup({"id": ID, "clone": "rbd-lab/" + ID}, s, self.cfg)
        self.assertEqual(out["remaining"], [])
        self.assertEqual((s.images, s.snaps), (set(), set()))
        with self.assertRaises(extract.Refused):
            extract.run_cleanup({"id": ID, "clone": "rbd-lab/some-other-image"}, s, self.cfg)

    def test_a_stale_journal_from_a_dead_call_is_torn_down_at_the_next_extract(self):
        s = self.system()
        j = Journal(self.cfg["state_dir"], "rl-7-old-ev")
        j.intend("rbd_clone", "rbd-lab/rl-7-old-ev")
        s.images.add("rbd-lab/rl-7-old-ev")
        old = os.path.join(self.cfg["state_dir"], "rl-7-old-ev.json")
        os.utime(old, (1, 1))
        extract.run_extract(self.req([{"path": "/etc/os-release"}]), s, self.cfg)
        self.assertNotIn("rbd-lab/rl-7-old-ev", s.images)
        self.assertFalse(os.path.exists(old))

    def test_second_rbd_disk_gets_its_own_clone_name(self):
        s = self.system(parts={"/dev/nbd0": [("/dev/nbd0p2", "ext4")]})
        out = extract.run_extract(self.req([{"path": "/etc/os-release"}], disks=["rbd:rbd-lab/d1", "rbd:rbd-lab/d2"]), s, self.cfg)
        clones = [c[-1] for c in s.commands if c[:2] == ["rbd", "clone"]]
        self.assertEqual(clones, ["rbd-lab/" + ID, "rbd-lab/" + ID + "-d2"])
        self.assertEqual(out["remaining"], [])

    def test_keep_content_larger_than_the_cap_returns_the_head_and_says_so(self):
        s = self.system(volumes={"/dev/nbd0p2": {"big.bin": b"z" * 5000}})
        out = extract.run_extract(self.req([{"path": "/big.bin", "keep_content": True}], max_content=1000), s, self.cfg)
        f = out["files"][0]
        self.assertTrue(f["content_truncated"])
        self.assertNotIn("content_b64", f)
        self.assertEqual(f["size"], 5000)

    def test_a_partition_table_read_after_the_connect_is_waited_for(self):
        # L1: right after qemu-nbd --connect only the bare disk (no filesystem) is listed; the partitions follow a moment later
        s = self.system()
        later = s.parts["/dev/nbd0"]
        calls = {"n": 0}

        def partitions(dev):
            calls["n"] += 1
            return [("/dev/nbd0", "")] if calls["n"] < 3 else later
        s.partitions = partitions
        out = extract.run_extract(self.req([{"path": "/etc/os-release"}]), s, self.cfg)
        self.assertTrue(out["files"][0]["ok"], out)
        self.assertEqual(calls["n"], 3)

    def test_an_nbd_device_that_lingers_after_disconnect_is_waited_for_not_reported(self):
        # L1: /sys/block/nbdN/pid goes 100-200 ms after qemu-nbd --disconnect returns
        s = self.system()
        lag = {"n": 0}
        real = s.is_connected

        def is_connected(dev):
            if dev not in s.nbd and lag["n"] < 3:
                lag["n"] += 1
                return True
            return real(dev)
        s.is_connected = is_connected
        out = extract.run_extract(self.req([{"path": "/etc/os-release"}]), s, self.cfg)
        self.assertEqual(out["remaining"], [])
        self.assertEqual(lag["n"], 3)


class PartitionsTest(unittest.TestCase):
    def test_flat_lsblk_rows_keep_partitions_and_blkid_fills_a_missing_type(self):
        from rlw.system import System
        lsblk = json.dumps({"blockdevices": [{"path": "/dev/nbd4", "fstype": None, "type": "disk"},
                                             {"path": "/dev/nbd4p1", "fstype": None, "type": "part"},
                                             {"path": "/dev/nbd4p15", "fstype": "vfat", "type": "part"}]})
        sysm = System.__new__(System)
        seen = []

        def run(argv, timeout=120, check=True, privileged=True):
            seen.append(argv[0])
            if argv[0] == "lsblk":
                return 0, lsblk, ""
            return (0, "ext4\n", "") if argv[-1] == "/dev/nbd4p1" else (2, "", "")
        sysm.run = run
        self.assertEqual(sysm.partitions("/dev/nbd4"), [("/dev/nbd4p1", "ext4"), ("/dev/nbd4p15", "vfat")])
        self.assertEqual(seen, ["lsblk", "blkid"])


if __name__ == "__main__":
    unittest.main()
