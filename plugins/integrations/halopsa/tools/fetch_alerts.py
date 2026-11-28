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
"""Read-only: fetch CloudStack listAlerts (and optionally listEvents) into a JSON file. Credentials come from the austin-mcp-secrets env file and are never printed."""
import base64, hashlib, hmac, json, sys, urllib.parse, urllib.request

ENV = "/Users/damian/Documents/austin-mcp-secrets/cloudstack.env"


def load_env():
    d = {}
    for line in open(ENV):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            d[k.strip()] = v.strip().strip('"').strip("'")
    return d


def call(env, command, **params):
    p = {"command": command, "response": "json", "apikey": env["CLOUDSTACK_API_KEY"]}
    p.update({k: str(v) for k, v in params.items()})
    q = "&".join("%s=%s" % (k, urllib.parse.quote(p[k], safe="")) for k in sorted(p, key=str.lower))
    sig = base64.b64encode(hmac.new(env["CLOUDSTACK_SECRET_KEY"].encode(), q.lower().encode(), hashlib.sha1).digest()).decode()
    url = env["CLOUDSTACK_API_URL"] + "?" + q + "&signature=" + urllib.parse.quote(sig, safe="")
    req = urllib.request.Request(url, headers={"User-Agent": "halopsa-tickets-dryrun/1.0"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.load(r)


def main():
    out, what = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "alerts"
    maxpages = int(sys.argv[3]) if len(sys.argv) > 3 else 40
    env = load_env()
    rows, page = [], 1
    cmd, key = ("listAlerts", "alert") if what == "alerts" else ("listEvents", "event")
    while page <= maxpages:
        r = call(env, cmd, page=page, pagesize=500)
        body = r[cmd.lower() + "response"]
        got = body.get(key, [])
        rows.extend(got)
        if len(got) < 500:
            break
        page += 1
    json.dump(rows, open(out, "w"))
    print("rows", len(rows), "pages", page)


main()
