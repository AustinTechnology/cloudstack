#!/usr/bin/env python3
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
"""Builds rl-worker.pyz deterministically (sorted entries, fixed timestamps, stored not compressed) so the same source gives the same SHA-256 on any
machine, and writes rl-worker.pyz.sha256. The hash is what the worker's allowed.sha256 and the plugin's worker record both hold.

usage: build.py [output-dir]    (default: ./dist)
"""
import hashlib
import os
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))


def sources():
    out = [("__main__.py", os.path.join(HERE, "__main__.py"))]
    pkg = os.path.join(HERE, "rlw")
    for name in sorted(os.listdir(pkg)):
        if name.endswith(".py"):
            out.append(("rlw/" + name, os.path.join(pkg, name)))
    return out


def build(outdir):
    os.makedirs(outdir, exist_ok=True)
    target = os.path.join(outdir, "rl-worker.pyz")
    with zipfile.ZipFile(target, "w", zipfile.ZIP_STORED) as z:
        for arc, path in sources():
            info = zipfile.ZipInfo(arc, date_time=(2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_STORED
            info.external_attr = 0o644 << 16
            with open(path, "rb") as f:
                z.writestr(info, f.read())
    with open(target, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    with open(target + ".sha256", "w") as f:
        f.write(digest + "  rl-worker.pyz\n")
    return target, digest


if __name__ == "__main__":
    t, d = build(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "dist"))
    print("%s %s" % (d, t))
