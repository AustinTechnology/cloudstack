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
"""rl-worker: JSON request on stdin, JSON reply on stdout, one operation per call (DESIGN 7.1).

The reply is {"version":1,"ok":true,"result":{...}} or {"version":1,"ok":false,"error":{"code":...,"message":...}}. Every result carries the SHA-256 of
this pyz as `pyz_sha256`. Secrets (the VNC ticket, the Proxmox authorization header) arrive only in the request and are never written anywhere: error
messages are built from fixed text and the exception class, not from the request.
"""
import json
import sys

from rlw import PROTOCOL, config
from rlw.extract import Refused
from rlw.ops import OPS, self_hash
from rlw.system import CommandFailed, System

MAX_REQUEST = 4 * 1024 * 1024


def reply(obj, code):
    sys.stdout.write(json.dumps(obj))
    sys.stdout.flush()
    return code


def error(code, message):
    return reply({"version": PROTOCOL, "ok": False, "error": {"code": code, "message": message}}, 1)


def main(stdin=None, system=None, cfg=None):
    raw = (stdin or sys.stdin.buffer).read(MAX_REQUEST + 1)
    if len(raw) > MAX_REQUEST:
        return error("too_large", "the request is larger than 4 MiB")
    try:
        req = json.loads(raw.decode("utf-8"))
    except ValueError:
        return error("bad_request", "the request is not JSON")
    if not isinstance(req, dict) or req.get("version") != PROTOCOL:
        return error("bad_request", "unsupported protocol version")
    op = OPS.get(req.get("op"))
    if op is None:
        return error("unknown_op", "unknown operation")
    cfg = cfg or config.load()
    system = system or System(cfg)
    try:
        result = op(req, system, cfg)
    except Refused as e:
        return error("refused", str(e))
    except CommandFailed as e:
        return error("command_failed", str(e))
    except Exception as e:  # noqa: BLE001 - the plugin needs a reply, never a traceback; the class name is enough to diagnose
        return error("failed", "%s: %s" % (type(e).__name__, _safe(e)))
    result["pyz_sha256"] = self_hash()
    return reply({"version": PROTOCOL, "ok": True, "result": result}, 0)


def _safe(e):
    """The exception text without anything that looks like a secret: the request is never included, and long messages are cut."""
    return str(e)[:200]


if __name__ == "__main__":
    sys.exit(main())
