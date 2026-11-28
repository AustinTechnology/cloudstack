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
"""Read-only: builds the 'world' the dry-run harness evaluates against, from a CloudStack API (credentials from the austin-mcp-secrets env file, never printed).
Output (JSON): domains, vms, hosts, siteconnections. The harness joins them with the dated customer mapping and the listAlerts dump."""
import json, sys
sys.path.insert(0, __file__.rsplit("/", 1)[0])
import importlib.util

spec = importlib.util.spec_from_file_location("fa", __file__.rsplit("/", 1)[0] + "/fetch_alerts.py")
src = open(__file__.rsplit("/", 1)[0] + "/fetch_alerts.py").read().replace("\nmain()\n", "\n")
ns = {}
exec(compile(src, "fetch_alerts", "exec"), ns)
call, load_env = ns["call"], ns["load_env"]


def pages(env, cmd, key, **kw):
    rows, page = [], 1
    while True:
        r = call(env, cmd, page=page, pagesize=500, **kw)
        body = r[cmd.lower() + "response"]
        got = body.get(key, [])
        rows.extend(got)
        if len(got) < 500:
            return rows
        page += 1


def main():
    env = load_env()
    out = {}
    out["domains"] = [{"id": d["id"], "name": d["name"], "path": d.get("path"), "parent": d.get("parentdomainid")} for d in pages(env, "listDomains", "domain", listall="true")]
    out["vms"] = [{"id": v["id"], "name": v["name"], "instancename": v.get("instancename"), "domainid": v["domainid"], "state": v.get("state"), "hypervisor": v.get("hypervisor")}
                  for v in pages(env, "listVirtualMachines", "virtualmachine", listall="true", details="min")]
    out["hosts"] = [{"id": h["id"], "name": h["name"], "state": h.get("state"), "resourcestate": h.get("resourcestate")} for h in pages(env, "listHosts", "host")]
    try:
        sc = pages(env, "listSiteConnections", "siteconnection")
        out["siteconnections"] = [{"id": c["id"], "name": c.get("name"), "domainid": c.get("domainid"), "keys": sorted(c.keys())[:6]} for c in sc]
    except Exception as e:  # the API may not exist on the live server
        out["siteconnections"] = []
        out["siteconnections_error"] = str(e)[:200]
    json.dump(out, open(sys.argv[1], "w"))
    print({k: len(v) if isinstance(v, list) else v for k, v in out.items()})


main()
