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
"""Turns Docs/HaloPSA/CUSTOMER-MAPPING.md into the JSON rows that the importHaloCustomerMappings API reads.

Usage:  mapping_md_to_json.py CUSTOMER-MAPPING.md [--summary] > rows.json

Sections read (DESIGN.md section 2.1 rule 8):
  1, 2, 3  domain rows (domain path, uuid, Halo client, class, billable, status, effective from)
  4a       VM rows -> resource scope (VM, class, billable, Halo client, status, effective from)
Section 4b (Halo clients without a domain) is not imported. The API decides the outcome per row (create, skip-identical, conflict,
skip-no-client, skip-not-confirmed); --summary prints only the counts that can be known from the file alone.
"""
import json
import re
import sys


def cells(line):
    parts = [c.strip() for c in line.strip().strip("|").split("|")]
    return [re.sub(r"\*+", "", c).strip() for c in parts]


def client(cell):
    m = re.match(r"^(\d+)\s*(.*)$", cell.strip())
    if not m:
        return None, None
    name = m.group(2).strip()
    return int(m.group(1)), name or None


def klass(cell):
    return re.split(r"[\s:(]", cell.strip(), 1)[0].lower() or "customer"


def tables(text):
    """Yield (section number as text, header cells, rows) for every markdown table under a numbered ## heading."""
    section = None
    header = None
    rows = []
    for line in text.splitlines():
        h = re.match(r"^##\s+(\d+[a-z]?)\.", line)
        if h:
            if header:
                yield section, header, rows
            section, header, rows = h.group(1), None, []
            continue
        h2 = re.match(r"^\*\*(\d+[ab])\.", line)
        if h2:
            if header:
                yield section, header, rows
            section, header, rows = h2.group(1), None, []
            continue
        if line.startswith("|"):
            c = cells(line)
            if header is None:
                header = [x.lower() for x in c]
            elif not set("".join(c)) <= set("-: "):
                rows.append(c)
        elif header and line.strip() == "":
            continue
        elif header and not line.startswith("|"):
            yield section, header, rows
            header, rows = None, []
    if header:
        yield section, header, rows


def convert(text):
    out = []
    for section, header, rows in tables(text):
        if section in ("1", "2", "3") and header[0].startswith("domain path"):
            for r in rows:
                d = dict(zip(header, r))
                cid, cname = client(d.get("halo client", ""))
                out.append({
                    "scope": "domain", "domain_path": d["domain path"], "domain_uuid": d.get("domain uuid"),
                    "halo_client_id": cid, "halo_client_name": cname, "service_class": klass(d.get("class", "customer")),
                    "billable": d.get("billable", "y").lower().startswith("y"), "status": d.get("status", ""),
                    "valid_from": d.get("effective from") or "2026-11-29", "source": "section " + section,
                })
        elif section == "4a" and header[0] == "vm":
            for r in rows:
                d = dict(zip(header, r))
                cid, cname = client(d.get("halo client", ""))
                where = re.search(r"\(in (ROOT[\w/.\-]*)\)", d["vm"])
                domain = where.group(1) if where else "ROOT"
                names = [n.strip() for n in re.sub(r"\s*\(.*?\)", "", d["vm"]).split(" / ")]
                for n in names:
                    out.append({
                        "scope": "resource", "resource_type": "VirtualMachine", "resource_name": n, "resource_domain_path": domain,
                        "halo_client_id": cid, "halo_client_name": cname, "service_class": klass(d.get("class", "customer")),
                        "billable": d.get("billable", "y").lower().startswith("y"), "status": d.get("status", ""),
                        "valid_from": d.get("effective from") or "2026-11-29", "source": "section 4a",
                    })
    return out


def summary(rows):
    s: dict = {"total": len(rows), "no_client": 0, "not_confirmed": 0, "candidates": 0}
    by = {}
    for r in rows:
        if r["halo_client_id"] is None:
            s["no_client"] += 1
        elif not r["status"].lower().startswith("confirmed"):
            s["not_confirmed"] += 1
        else:
            s["candidates"] += 1
            k = "%s/%s/billable=%d" % (r["scope"], r["service_class"], int(r["billable"]))
            by[k] = by.get(k, 0) + 1
    s["candidates_by_kind"] = by
    return s


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if not args:
        sys.exit(__doc__)
    result = convert(open(args[0], encoding="utf-8").read())
    if "--summary" in sys.argv:
        print(json.dumps(summary(result), indent=1))
    else:
        json.dump(result, sys.stdout, indent=1)
        print()
