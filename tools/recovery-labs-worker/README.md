<!--
Licensed to the Apache Software Foundation (ASF) under one
or more contributor license agreements.  See the NOTICE file
distributed with this work for additional information
regarding copyright ownership.  The ASF licenses this file
to you under the Apache License, Version 2.0 (the
"License"); you may not use this file except in compliance
with the License.  You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
KIND, either express or implied.  See the License for the
specific language governing permissions and limitations
under the License.
-->
# rl-worker: the Recovery Labs evidence worker

One standing Linux VM per target cluster (DESIGN 7.1). It takes the console screenshot of a restored lab VM and reads the files that prove a restore. It has
**no NIC on a lab VLAN**: it reaches the Proxmox nodes (API 8006), the Ceph public network and the management server's SSH only.

The worker is the Python standard library only (3.9 or newer, Debian 12 has 3.11). It is built into one file, `rl-worker.pyz`, whose SHA-256 is the trust anchor.

## Protocol

One JSON request on stdin, one JSON reply on stdout. `{"version":1,"ok":true,"result":{...,"pyz_sha256":"..."}}` or `{"version":1,"ok":false,"error":{"code":"...","message":"..."}}` (exit 1).

| op | request | result |
|---|---|---|
| `capabilities` | none | `tools` (qemu-nbd, rbd, mount, blkid, lsblk, ntfs-3g, umount present), `privileged`, `ntfs3`, `ceph_conf`, `python` |
| `screenshot` | `pve`: `host`, `api_port`, `node`, `vmid`, `vnc_port`, `ticket`, `authorization`, `validate_tls`; `timeout` | `png_b64`, `sha256`, `width`, `height`, `blank`, `transport` |
| `extract` | `id` (`rl-<run>-<vm>-ev`), `disks` (`rbd:<pool>/<image>` or `file:<path>` under the configured roots), `files` (`index`, `path`, `volume_hint`, `keep_content`), `max_content` | `method`, `files[]` (`ok`, `size`, `sha256`, `mtime`, `head_b64`, `content_b64`, or `unavailable` / `error`), `remaining`, `notes` |
| `cleanup` | `id`, optional `clone` (`<pool>/<id>`) | `remaining` (empty when everything is verified gone) |

Secrets (the VNC ticket, the Proxmox `Authorization` header) exist only in the request. Errors are built from fixed text, never from the request.

## Build

```
python3 tools/recovery-labs-worker/build.py dist      # prints "<sha256> dist/rl-worker.pyz", writes dist/rl-worker.pyz.sha256
```

The build is deterministic (sorted entries, fixed timestamps, no compression): the same source gives the same hash on any machine. That hash goes into three places: the worker's `/etc/rl-worker/allowed.sha256`, the plugin's worker record (`pyzsha256`, or adopted by `testRecoveryLabWorker pin=true`).

## Install on the worker VM (root)

```
apt-get install -y qemu-utils ntfs-3g ceph-common python3 sudo          # lsblk, mount, blkid come with util-linux
useradd -r -m -s /bin/sh rlworker   # needs a real shell: sshd runs the forced command as "<login shell> -c <command>", so nologin refuses it (found in L1)
install -d -o root -g root -m 0755 /opt/rl-worker /etc/rl-worker /var/lib/rl-worker/state
install -o root -g root -m 0644 rl-worker.pyz /opt/rl-worker/rl-worker.pyz
cut -d' ' -f1 rl-worker.pyz.sha256 > /etc/rl-worker/allowed.sha256 && chmod 0644 /etc/rl-worker/allowed.sha256   # one hash per line
install -o root -g root -m 0755 rl-worker-wrapper /usr/local/sbin/rl-worker-wrapper
echo 'rlworker ALL=(root) NOPASSWD: /usr/bin/python3 /opt/rl-worker/rl-worker.pyz' > /etc/sudoers.d/rl-worker
chmod 0440 /etc/sudoers.d/rl-worker && visudo -cf /etc/sudoers.d/rl-worker
echo nbd > /etc/modules-load.d/rl-worker.conf; echo 'options nbd max_part=16' > /etc/modprobe.d/rl-worker.conf; modprobe nbd max_part=16
```

The worker runs as root (through that one sudoers line) because `qemu-nbd` and `mount` need it. What keeps that safe: the key can only start the wrapper; the wrapper starts only a pyz in `allowed.sha256` that lives in a root-owned directory; the pyz validates every argument (ids, disk forms, paths, no `..`), runs fixed argv lists with no shell, mounts read-only with `nodev,nosuid,noexec`, never executes anything from a guest, and refuses a path that resolves outside its mount.

Then add the **install line** that `addRecoveryLabWorker` returned to `/home/rlworker/.ssh/authorized_keys` (create the directory 0700 and the file 0600, owned by `rlworker`; the home directory must not be group-writable). Restrict the SSH daemon to the management server if you can (`from="..."` in the line, or a firewall).

Ceph: a cephx key `client.recoverylabs` with the `rbd` profile on the lab pools (and read-only on the `veeam-restore` CephFS if an Instant Recovery disk is read in place), in `/etc/ceph/`. For `file:` disks, mount the `veeam-restore` CephFS on the worker at the same path Proxmox uses (default allowed roots: `/mnt/pve/`, `/mnt/rl-restore/`, `/var/lib/rl-worker/disks/`).

Optional `/etc/rl-worker/config.json` overrides: `state_dir`, `run_dir`, `file_roots`, `ceph_id` (default `recoverylabs`), `ceph_conf`, `hash_limit_bytes`, `stale_seconds`.

Pin it from the management server: **Test and pin** on the Workers page (or `testRecoveryLabWorker id=<id> pin=true`). Compare the host key fingerprint and the pyz hash it shows with `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` and `sha256sum /opt/rl-worker/rl-worker.pyz` on the worker first.

## What a call leaves behind, and how it is cleaned

Every snapshot, clone, nbd device and mount is written to `/var/lib/rl-worker/state/<id>.json` before it is made and marked after. `extract` tears everything down in reverse in a `finally`, and reports `remaining` (empty when each delete was read back as gone). A journal older than three hours (a call that never finished) is torn down at the start of the next `extract`. The plugin's reaper calls `cleanup` for a leftover `rbd_clone` or `worker_mount` row.

## Tests

```
cd tools/recovery-labs-worker && python3 -m unittest discover -s tests -t . -v
```

Covers the DES vectors, a fake RFB server over a socket and over a WebSocket (auth, 3.3 and 3.8, blank detection, a wrong ticket, pings and fragments), and extraction over a scripted `qemu-nbd` / `mount` / `rbd` (read-only options, ntfs3 then ntfs-3g, BitLocker and ReFS, symlink escape, Q7 failure, leftover cleanup). The plugin's `SshdEndToEndTest` (`-Drl.e2e=true -Drl.worker.src=<this dir>`) runs the built pyz behind a real unprivileged `sshd` with the plugin's own key, the pinned host key and the wrapper's hash check.
