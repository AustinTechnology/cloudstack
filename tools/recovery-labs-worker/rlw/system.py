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
"""Everything the worker does to the machine it runs on, behind one class, so the extraction logic is tested with a scripted copy.

The worker runs as root (the wrapper starts it through one sudoers line), so commands run directly. Every command is a fixed argv list built from
validated values: nothing goes through a shell.
"""
import fcntl
import glob
import json
import os
import subprocess
import time


class CommandFailed(Exception):
    def __init__(self, argv, rc, err):
        Exception.__init__(self, "%s failed (%s): %s" % (os.path.basename(argv[0]), rc, (err or "").strip()[-300:]))
        self.rc = rc


class System(object):
    def __init__(self, config):
        self.cfg = config
        self.prefix = [] if os.geteuid() == 0 else ["sudo", "-n"]

    def run(self, argv, timeout=120, check=True, privileged=True):
        full = (self.prefix if privileged else []) + list(argv)
        try:
            p = subprocess.run(full, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout)
        except FileNotFoundError:
            raise CommandFailed(argv, 127, "not installed")
        except subprocess.TimeoutExpired:
            raise CommandFailed(argv, 124, "timed out")
        out, err = p.stdout.decode("utf-8", "replace"), p.stderr.decode("utf-8", "replace")
        if check and p.returncode != 0:
            raise CommandFailed(argv, p.returncode, err or out)
        return p.returncode, out, err

    def sleep(self, seconds):
        time.sleep(seconds)

    def ensure_nbd(self):
        if not glob.glob("/sys/block/nbd0"):
            self.run(["modprobe", "nbd", "max_part=16"])

    def pick_nbd(self):
        """A free /dev/nbdN. The lock covers the pick and the connect that follows in the caller, so two calls never take the same device."""
        self.ensure_nbd()
        os.makedirs(self.cfg["run_dir"], exist_ok=True)
        self._lock = open(os.path.join(self.cfg["run_dir"], "nbd.lock"), "w")
        fcntl.flock(self._lock, fcntl.LOCK_EX)
        for i in range(16):
            name = "nbd%d" % i
            if os.path.exists("/sys/block/%s" % name) and not os.path.exists("/sys/block/%s/pid" % name):
                return "/dev/" + name
        self.release_nbd_lock()
        raise CommandFailed(["nbd"], 1, "no free /dev/nbd device")

    def release_nbd_lock(self):
        lock = getattr(self, "_lock", None)
        if lock is not None:
            fcntl.flock(lock, fcntl.LOCK_UN)
            lock.close()
            self._lock = None

    def is_connected(self, dev):
        return os.path.exists("/sys/block/%s/pid" % os.path.basename(dev))

    def partitions(self, dev):
        """[(path, fstype)] for the partitions of the device, or the device itself when it carries a filesystem directly."""
        rc, out, _ = self.run(["lsblk", "-J", "-o", "PATH,FSTYPE,TYPE", dev], check=False)
        if rc != 0:
            return []
        try:
            tree = json.loads(out)["blockdevices"]
        except (ValueError, KeyError):
            return []
        rows = []
        for d in tree:
            rows.append(d)
            rows += d.get("children") or []
        if any(r.get("type") == "part" for r in rows):
            rows = [r for r in rows if r.get("type") == "part"]
        found = []
        for r in rows:
            fstype = r.get("fstype") or ""
            if not fstype:
                # lsblk reads FSTYPE from the udev database, which lags a fresh nbd connect; ask blkid to probe the device itself
                rc, out, _ = self.run(["blkid", "-p", "-s", "TYPE", "-o", "value", r["path"]], check=False)
                fstype = out.strip() if rc == 0 else ""
            found.append((r["path"], fstype))
        return found

    def is_mounted(self, mountpoint):
        real = os.path.realpath(mountpoint)
        try:
            with open("/proc/mounts") as f:
                return any(line.split()[1] == real for line in f)
        except OSError:
            return False

    def rbd(self, args, check=True):
        base = ["rbd"]
        if self.cfg.get("ceph_id"):
            base += ["--id", self.cfg["ceph_id"]]
        if self.cfg.get("ceph_conf"):
            base += ["--conf", self.cfg["ceph_conf"]]
        return self.run(base + list(args), check=check, privileged=False)

    def rbd_exists(self, spec):
        return self.rbd(["info", spec], check=False)[0] == 0

    def rbd_snap_exists(self, image, snap):
        rc, out, _ = self.rbd(["snap", "ls", "--format", "json", image], check=False)
        if rc != 0:
            return False
        try:
            return any(s.get("name") == snap for s in json.loads(out))
        except ValueError:
            return False

    def rbd_parent(self, spec):
        rc, out, _ = self.rbd(["info", "--format", "json", spec], check=False)
        if rc != 0:
            return None
        try:
            p = json.loads(out).get("parent")
            return (p["pool"] + "/" + p["image"], p["snapshot"]) if p else None
        except (ValueError, KeyError):
            return None
