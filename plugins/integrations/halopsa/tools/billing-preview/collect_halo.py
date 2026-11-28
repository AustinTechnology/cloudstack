#!/usr/bin/env python3
"""Read-only export of production Halo data for the billing preview harness: every recurring invoice with its lines, and the client names.

Halo token call plus GET requests only. Credentials are read in memory from austin-mcp-secrets/halopsa.env and never printed.
Writes <this dir>/halo/{recurring_invoices.json,clients.json}.
"""
import json
import os
import ssl
import sys
import time
import urllib.parse
import urllib.request

ENV = os.path.expanduser("~/Documents/austin-mcp-secrets/halopsa.env")
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "halo")
os.makedirs(out, mode=0o700, exist_ok=True)

env = {}
for line in open(ENV):
    line = line.strip()
    if line and not line.startswith("#") and "=" in line:
        k, v = line.split("=", 1)
        env[k.strip()] = v.strip().strip('"').strip("'")
base = env["HALOPSA_BASE_URL"].rstrip("/")
ctx = ssl.create_default_context()


def token():
    form = urllib.parse.urlencode({"grant_type": "client_credentials", "client_id": env["HALOPSA_CLIENT_ID"], "client_secret": env["HALOPSA_CLIENT_SECRET"],
                                   "scope": env.get("HALOPSA_SCOPE", "all")}).encode()
    url = base + "/auth/token" + ("?tenant=" + env["HALOPSA_TENANT"] if env.get("HALOPSA_TENANT") else "")
    req = urllib.request.Request(url, data=form, headers={"User-Agent": "hermes-halopsa-preview"})
    return json.loads(urllib.request.urlopen(req, timeout=30, context=ctx).read())["access_token"]


TOK = token()


def get(path, params):
    url = base + "/api/" + path + "?" + urllib.parse.urlencode(params)
    for i in range(5):
        try:
            req = urllib.request.Request(url, headers={"Authorization": "Bearer " + TOK, "User-Agent": "hermes-halopsa-preview"})
            return json.loads(urllib.request.urlopen(req, timeout=60, context=ctx).read())
        except urllib.error.HTTPError as e:
            if e.code in (429, 500, 502, 503, 504):
                time.sleep(3 + 3 * i)
                continue
            raise
    raise SystemExit("giving up on " + path)


def paged(path, key, size, extra):
    rows, page = [], 1
    while True:
        r = get(path, dict(extra, pageinate="true", page_no=page, page_size=size))
        got = r.get(key, [])
        rows += got
        print(path, "page", page, len(rows), "of", r.get("record_count"), flush=True)
        if len(got) < size or (r.get("record_count") and len(rows) >= r["record_count"]):
            return rows
        page += 1
        time.sleep(1)


ris = paged("RecurringInvoice", "invoices", 10, {"includelines": "true"})
json.dump(ris, open(out + "/recurring_invoices.json", "w"))
clients = paged("Client", "clients", 100, {"includeinactive": "true", "includeactive": "true"})
json.dump([{"id": c["id"], "name": c.get("name"), "inactive": c.get("inactive")} for c in clients], open(out + "/clients.json", "w"))
print("done", len(ris), len(clients))
