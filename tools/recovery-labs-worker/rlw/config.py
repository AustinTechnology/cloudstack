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
"""Settings of a worker, from /etc/rl-worker/config.json (or $RL_WORKER_CONFIG). Everything has a default."""
import json
import os

DEFAULTS = {
    "state_dir": "/var/lib/rl-worker/state",
    "run_dir": "/run/rl-worker",
    # a `file:` disk is only opened under these roots: the worker must not become a way to read any file on the host
    "file_roots": ["/mnt/pve/", "/mnt/rl-restore/", "/var/lib/rl-worker/disks/"],
    "ceph_id": "recoverylabs",
    "ceph_conf": "/etc/ceph/ceph.conf",
    "hash_limit_bytes": 4 * 1024 * 1024 * 1024,
    "stale_seconds": 3 * 3600,
}


def load():
    cfg = dict(DEFAULTS)
    path = os.environ.get("RL_WORKER_CONFIG", "/etc/rl-worker/config.json")
    if os.path.exists(path):
        with open(path) as f:
            cfg.update(json.load(f))
    return cfg
