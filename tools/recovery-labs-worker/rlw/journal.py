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
"""The worker's own write-ahead journal: every clone, device and mount is recorded before it is made and marked after, so a crash or a lost SSH
session leaves a list the next call (or the plugin's reaper, through `cleanup`) can tear down. A resource is `deleted` only when the delete was read
back.
"""
import json
import os
import time


class Journal(object):
    def __init__(self, state_dir, ident):
        self.path = os.path.join(state_dir, ident + ".json")
        self.ident = ident
        self.steps = []
        if os.path.exists(self.path):
            with open(self.path) as f:
                data = json.load(f)
            self.steps = data.get("steps", [])
            self.created = data.get("created", time.time())
        else:
            self.created = time.time()

    def _save(self):
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w") as f:
            json.dump({"id": self.ident, "created": self.created, "steps": self.steps}, f)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, self.path)

    def intend(self, kind, ref):
        self.steps.append({"kind": kind, "ref": ref, "state": "intended"})
        self._save()
        return len(self.steps) - 1

    def created_(self, index):
        self.steps[index]["state"] = "created"
        self._save()

    def open_steps(self):
        return [s for s in self.steps if s["state"] != "deleted"]

    def finish(self):
        """Forget the journal once nothing is left."""
        if not self.open_steps() and os.path.exists(self.path):
            os.remove(self.path)

    def mark_deleted(self, step):
        step["state"] = "deleted"
        self._save()


def stale_ids(state_dir, max_age_seconds):
    """Journals older than the limit: a call that never finished."""
    out = []
    if not os.path.isdir(state_dir):
        return out
    for name in os.listdir(state_dir):
        if name.endswith(".json"):
            path = os.path.join(state_dir, name)
            if time.time() - os.path.getmtime(path) > max_age_seconds:
                out.append(name[:-5])
    return out
