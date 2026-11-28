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
"""Joins the listAlerts dump, the live world (domains, VMs, hosts, site connections) and the draft customer mapping into the single JSON the dry-run harness
(AlertDryRunReportTest) reads. Only confirmed mapping rows with a Halo client are used, as the mapping importer does. Usage:
  prep_dryrun.py alerts.json world.json mapping_rows.json out.json"""
import json, sys

alerts, world, mapping = [json.load(open(p)) for p in sys.argv[1:4]]
out_path = sys.argv[4]
dom_by_path = {d["path"]: d for d in world["domains"]}
vm_by_name = {}
for v in world["vms"]:
    vm_by_name.setdefault(v["name"], v)
rows, skipped = [], []
for m in mapping:
    if m.get("halo_client_id") is None or not str(m.get("status", "")).lower().startswith("confirmed"):
        skipped.append(m.get("domain_path") or m.get("resource_name"))
        continue
    base = {"client": m["halo_client_id"], "class": m["service_class"], "billable": m["billable"]}
    if m["scope"] == "domain":
        d = dom_by_path.get(m["domain_path"])
        if d:
            rows.append(dict(base, scope="domain", domain_uuid=d["id"]))
        else:
            skipped.append(m["domain_path"])
    else:
        v = vm_by_name.get(m["resource_name"])
        if v:
            rows.append(dict(base, scope="resource", vm_uuid=v["id"]))
        else:
            skipped.append(m["resource_name"])
res = {
    "alerts": [{"id": a["id"], "name": a["name"], "subject": a["description"], "sent": a["sent"]} for a in alerts],
    "domains": [{"uuid": d["id"], "parent": d.get("parent"), "path": d["path"]} for d in world["domains"]],
    "vms": [{"uuid": v["id"], "name": v["name"], "instancename": v.get("instancename"), "domain": v["domainid"], "state": v.get("state")} for v in world["vms"]],
    "hosts": [{"uuid": h["id"], "name": h["name"], "state": h.get("state"), "resourcestate": h.get("resourcestate")} for h in world["hosts"]],
    "sites": [{"uuid": c["id"], "name": c["name"], "domain": c.get("domainid")} for c in world["siteconnections"]],
    "mapping": rows,
}
json.dump(res, open(out_path, "w"))
print({k: len(v) for k, v in res.items()}, "mapping rows skipped:", len(skipped))
