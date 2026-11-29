#!/usr/bin/env python3
"""Independent recomputation of the harness preview (no shared code with the Java engine) as a cross-check.

Usage: crosscheck.py YYYY-MM LAST_DAY   (LAST_DAY = the usage day the subscription quantities are read from)
Compares per client x SKU: last-day quantity from the raw CloudStack usage export against out/preview-full-<month>.json "quantities" (lastDayQty).
Applies the same inputs as the harness: confirmed mapping rows with a client, treated as valid for the whole period, resource rows beating domain rows.
"""
import json
import re
import os
import sys
from collections import defaultdict

base = os.path.dirname(os.path.abspath(__file__))
month, last = sys.argv[1], sys.argv[2]
doms = {d["id"]: d for d in json.load(open("%s/%s/domains.json" % (base, month)))}
vms = json.load(open("%s/%s/vms.json" % (base, month)))
os_ = {o["id"]: (o.get("oscategoryname", "") + " " + o.get("description", "")).lower() for o in json.load(open("%s/%s/ostypes.json" % (base, month)))}
windows = {v["id"]: "windows" in os_.get(v.get("guestosid"), "") for v in vms}
by_name = defaultdict(list)
for v in vms:
    by_name[v["name"].lower()].append(v)

dom_map, vm_map = {}, {}
for r in json.load(open(base + "/map.json")):
    if r["status"] != "confirmed" or not r["halo_client_id"]:
        continue
    row = (r["halo_client_id"], r["service_class"], r["billable"])
    if r["scope"] == "domain":
        dom_map[r["domain_uuid"]] = row
    else:
        hits = [v for v in by_name.get(r["resource_name"].lower(), []) if v["domain"] == r["resource_domain_path"].split("/")[-1]]
        if len(hits) == 1:
            vm_map[hits[0]["id"]] = row


def resolve(vm, dom):
    if vm and vm in vm_map:
        return vm_map[vm]
    d = dom
    while d:
        if d in dom_map:
            return dom_map[d]
        d = doms[d].get("parentdomainid") if d in doms else None
    return None


try:
    FIXED = {o["id"]: (o["cpunumber"], o["memory"]) for o in json.load(open("%s/%s/serviceofferings.json" % (base, month))) if not o.get("iscustomized") and o.get("cpunumber")}
except OSError:
    FIXED = {}
GIB = 1024.0 ** 3
incomplete = 0
q = defaultdict(float)
for line in open("%s/%s/usage.jsonl" % (base, month)):
    j = json.loads(line)
    if not j["startdate"].startswith(last):
        continue
    t, h = j["usagetype"], float(j["rawusage"]) / 24.0
    vm = j.get("virtualmachineid")
    if vm and re.search(r" usage for [vsr]-\d+-VM \(", j.get("description", "")):
        vm = None  # the usage record carries a system VM's id: attributed by domain only
    res = resolve(vm, j["domainid"])
    if not res or res[1] != "customer" or not res[2]:
        continue
    c = res[0]
    if t == 2:
        cpu, mem = j.get("cpunumber"), j.get("memory")
        if cpu is None and j.get("offeringid") in FIXED:
            cpu = FIXED[j["offeringid"]][0]
        if mem is None and j.get("offeringid") in FIXED:
            mem = FIXED[j["offeringid"]][1]
        win = windows.get(vm) if vm else ("windows" in (j.get("osdisplayname", "") + j.get("oscategoryname", "")).lower())
        if cpu is None or mem is None:
            incomplete += 1
        if cpu is not None:
            q[(c, "AustinCloud vCPU")] += cpu * h
        if mem is not None:
            q[(c, "AustinCloud Memory (RAM) GB")] += mem / 1024.0 * h
        if win and cpu is not None:
            q[(c, "Windows Server SPLA Licence vCPU")] += max(cpu, 8) * h
    elif t == 6:
        q[(c, "AustinCloud SSD Storage GB")] += j.get("size", 0) / GIB * h
    elif t == 3 and not j.get("issystem"):
        q[(c, "Dedicated IPv4 Address")] += h
    elif t == 28:
        q[(c, "AustinCloud Cold Storage for Backups GB")] += j.get("size", 0) / GIB * h  # last-day size, informational only (metered SKU averages over the period)

mine = {(int(x["clientId"]), x["sku"]): float(x["lastDayQty"]) for x in json.load(open("%s/out/preview-full-%s.json" % (base, month)))["quantities"]}
bad = 0
for k in sorted(set(q) | set(mine)):
    if k[1].startswith("AustinCloud Cold"):
        continue
    a, b = q.get(k, 0.0), mine.get(k, 0.0)
    if abs(a - b) > 0.01:
        bad += 1
        print("MISMATCH", k, "independent=%.4f engine=%.4f" % (a, b))
print("rows with unknown cpu/memory (reported, not counted):", incomplete)
print("compared %d client x SKU pairs, %d mismatches" % (len([k for k in set(q) | set(mine) if not k[1].startswith("AustinCloud Cold")]), bad))
sys.exit(1 if bad else 0)
