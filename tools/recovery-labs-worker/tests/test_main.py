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
import io
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

import importlib.util  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("rlworker_main", os.path.join(HERE, "..", "__main__.py"))
worker_main = importlib.util.module_from_spec(spec)
spec.loader.exec_module(worker_main)


class Capture(object):
    def __init__(self, request):
        self.stdin = io.BytesIO(request if isinstance(request, bytes) else json.dumps(request).encode())

    def run(self):
        out = io.StringIO()
        old = sys.stdout
        sys.stdout = out
        try:
            code = worker_main.main(stdin=self.stdin, cfg={"state_dir": "/nonexistent", "run_dir": "/nonexistent", "ceph_conf": "/nonexistent", "file_roots": []})
        finally:
            sys.stdout = old
        return code, json.loads(out.getvalue())


class ProtocolTest(unittest.TestCase):
    def test_capabilities_reports_tools_privilege_and_the_pyz_hash(self):
        code, r = Capture({"version": 1, "op": "capabilities"}).run()
        self.assertEqual(code, 0)
        self.assertTrue(r["ok"])
        for k in ("tools", "privileged", "python"):
            self.assertIn(k, r["result"])
        self.assertIn("pyz_sha256", r["result"])
        self.assertTrue(set(["qemu-nbd", "rbd", "mount", "blkid"]) <= set(r["result"]["tools"]))

    def test_malformed_requests_get_a_json_error_and_exit_1(self):
        for raw, code in ((b"not json", "bad_request"), (b"[]", "bad_request"), (json.dumps({"version": 2, "op": "capabilities"}).encode(), "bad_request"),
                          (json.dumps({"version": 1, "op": "rm -rf"}).encode(), "unknown_op"), (b"x" * (4 * 1024 * 1024 + 1), "too_large")):
            exit_code, r = Capture(raw).run()
            self.assertEqual(exit_code, 1)
            self.assertFalse(r["ok"])
            self.assertEqual(r["error"]["code"], code)

    def test_an_unreachable_proxmox_gives_an_error_that_carries_no_secret(self):
        request = {"version": 1, "op": "screenshot", "timeout": 2, "transport": "tcp",
                   "pve": {"host": "127.0.0.1", "node": "n", "vmid": "1", "vnc_port": 1, "ticket": "TICKET-SECRET-123", "authorization": "PVEAPIToken=u=TOKEN-SECRET-456"}}
        code, r = Capture(request).run()
        self.assertEqual(code, 1)
        self.assertFalse(r["ok"])
        text = json.dumps(r)
        self.assertNotIn("TICKET-SECRET-123", text)
        self.assertNotIn("TOKEN-SECRET-456", text)

    def test_a_missing_field_is_refused_with_the_field_name(self):
        code, r = Capture({"version": 1, "op": "screenshot", "pve": {"host": "h"}}).run()
        self.assertEqual(r["error"]["code"], "refused")
        self.assertIn("node", r["error"]["message"])


if __name__ == "__main__":
    unittest.main()
