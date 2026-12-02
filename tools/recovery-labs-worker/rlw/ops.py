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
"""The four operations: capabilities, screenshot, extract, cleanup. Each takes the parsed request and returns the result object."""
import base64
import hashlib
import os
import shutil
import sys
import time

from . import PROTOCOL, rfb, ws
from .extract import Refused, run_cleanup, run_extract

TOOLS = ("qemu-nbd", "rbd", "mount", "blkid", "lsblk", "ntfs-3g", "umount")


def self_hash():
    """SHA-256 of the pyz this process runs from, or 'dev' when run from a source tree."""
    path = sys.argv[0] if sys.argv and sys.argv[0].endswith(".pyz") else None
    if not path or not os.path.isfile(path):
        return "dev"
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def capabilities(req, system, cfg):
    tools = {t: shutil.which(t) is not None for t in TOOLS}
    fs = ""
    try:
        with open("/proc/filesystems") as f:
            fs = f.read()
    except OSError:
        pass
    return {"protocol": PROTOCOL, "tools": tools, "privileged": os.geteuid() == 0, "ntfs3": "ntfs3" in fs,
            "nbd": os.path.exists("/sys/block/nbd0") or os.path.exists("/sys/module/nbd") or os.path.exists("/lib/modules"),
            "ceph_conf": os.path.exists(cfg["ceph_conf"]), "state_dir": cfg["state_dir"], "python": sys.version.split()[0]}


def _need(obj, *names):
    for n in names:
        if n not in obj:
            raise Refused("the request lacks " + n)


def screenshot(req, system, cfg, opener=None):
    pve = req.get("pve")
    if not isinstance(pve, dict):
        raise Refused("the request lacks pve")
    _need(pve, "host", "node", "vmid", "vnc_port", "ticket")
    deadline = time.time() + float(req.get("timeout", 30))
    transport = req.get("transport", "websocket")
    if opener is not None:
        stream = opener(pve, deadline)
    elif transport == "tcp":
        stream = ws.open_vnc_tcp(pve["host"], pve["vnc_port"], deadline)
    else:
        _need(pve, "authorization")
        stream = ws.open_vnc_websocket(pve["host"], int(pve.get("api_port", 8006)), pve["node"], pve["vmid"], pve["vnc_port"], pve["ticket"],
                                       pve["authorization"], bool(pve.get("validate_tls", True)), deadline)
    try:
        # With generate-password=1 Proxmox protects the VNC server with that generated password; the ticket only opens the websocket.
        # Without it (older Proxmox) the ticket is also the VNC password.
        shot = rfb.screenshot(stream, pve.get("password") or pve["ticket"])
    finally:
        stream.close()
    return {"png_b64": base64.b64encode(shot["png"]).decode("ascii"), "sha256": hashlib.sha256(shot["png"]).hexdigest(), "width": shot["width"],
            "height": shot["height"], "blank": shot["blank"], "transport": transport}


def extract(req, system, cfg):
    return run_extract(req, system, cfg)


def cleanup(req, system, cfg):
    return run_cleanup(req, system, cfg)


OPS = {"capabilities": capabilities, "screenshot": screenshot, "extract": extract, "cleanup": cleanup}
