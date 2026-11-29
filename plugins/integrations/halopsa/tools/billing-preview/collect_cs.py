#!/usr/bin/env python3
"""Read-only export of production CloudStack data for the HaloPSA billing preview harness.

Usage: collect_cs.py YYYY-MM
Writes <this dir>/<month>/{usage.jsonl,domains.json,vms.json,ostypes.json,usage_server.json}. Signed GET list* calls only, through the shared csapi helper
(credentials are read in memory from austin-mcp-secrets and never printed). Usage is read one GMT day at a time, one usage type at a time, pagesize 200 (the API
answers 530/431 for wider windows).
"""
import calendar
import json
import os
import sys
import time

sys.path.insert(0, os.path.expanduser("~/.hermes/infrastructure-changes/cloudstack-saml-authentik"))
import csapi  # noqa: E402

TYPES = [2, 6, 3, 31, 28, 25, 27, 9]  # allocated VM, volume, IP, VPC, backup, VM snapshot (+ on primary), snapshot
month = sys.argv[1]
y, m = map(int, month.split("-"))
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), month)
os.makedirs(out, mode=0o700, exist_ok=True)


def call(cmd, params=None, tries=6):
    for i in range(tries):
        r = csapi.call(cmd, params)
        if isinstance(r, dict) and r.get("http_status") in (530, 502, 503, 504, 429):
            time.sleep(3 + 3 * i)
            continue
        return r
    raise SystemExit("giving up on %s %s: %s" % (cmd, params, str(r)[:200]))


def listing(cmd, key, params):
    rows, page = [], 1
    while True:
        p = dict(params, page=page, pagesize=200)
        r = call(cmd, p)
        body = next((v for k, v in r.items() if k.endswith("response")), r) if isinstance(r, dict) else {}
        if "errorcode" in body:
            raise SystemExit("%s failed: %s" % (cmd, body.get("errortext")))
        got = body.get(key, [])
        rows += got
        if len(got) < 200:
            return rows
        page += 1


doms = listing("listDomains", "domain", {"listall": "true", "details": "min"})
json.dump(doms, open(out + "/domains.json", "w"))
root = next(d["id"] for d in doms if d["name"] == "ROOT")
print("domains", len(doms), flush=True)
vms = listing("listVirtualMachines", "virtualmachine", {"listall": "true", "isrecursive": "true"})
json.dump([{k: v.get(k) for k in ("id", "name", "displayname", "domainid", "domain", "account", "accountid", "state", "serviceofferingname", "cpunumber", "memory", "guestosid", "templateid",
                                  "hypervisor", "created", "projectid")} for v in vms], open(out + "/vms.json", "w"))
print("vms", len(vms), flush=True)
os_ = listing("listOsTypes", "ostype", {})
json.dump(os_, open(out + "/ostypes.json", "w"))
json.dump(call("listUsageServerMetrics"), open(out + "/usage_server.json", "w"))
offs = listing("listServiceOfferings", "serviceoffering", {"listall": "true"})
json.dump([{k: o.get(k) for k in ("id", "name", "cpunumber", "memory", "iscustomized")} for o in offs], open(out + "/serviceofferings.json", "w"))
print("service offerings", len(offs), flush=True)

n = 0
with open(out + "/usage.jsonl", "w") as f:
    for d in range(1, calendar.monthrange(y, m)[1] + 1):
        day = "%04d-%02d-%02d" % (y, m, d)
        for t in TYPES:
            rows = listing("listUsageRecords", "usagerecord", {"startdate": day, "enddate": day, "type": t, "isrecursive": "true", "domainid": root})
            for r in rows:
                f.write(json.dumps(r) + "\n")
            n += len(rows)
        print(day, n, flush=True)
print("done", n)
