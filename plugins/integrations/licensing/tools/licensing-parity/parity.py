#!/usr/bin/env python3
"""Licensing parity sheet (DESIGN 9.3 step 2): HaloPSA's SPLA_VCPU against Licensing, per Halo client, for Damian's sign-off (Q13).

READ ONLY. It sends CloudStack API list calls and nothing else: no snapshot is created (it never calls HaloPSA's preview or apply, and
`listSplaUsage period= basis=bill` does not store anything), no Halo call is made by this script, nothing is written back. Credentials are read
inside the process from the environment or an env file and are never printed.

    python3 parity.py --period halo:2027-01 [--run <halo billing run id>] [--env-file ~/Documents/austin-mcp-secrets/cloudstack.env] [--out DIR]

Three reads feed one sheet (every figure is a quantity for the period):
  * licensing  : listSplaUsage period=<P> basis=bill, per domain and product, divided by the product's meterdivisor and rounded up per product
                 (the same arithmetic as LicensingMeterSource.read()), added up per meter and per Halo client;
  * HaloPSA    : listHaloBillingQuantities period=yyyy-MM (per client and item, the SPLA_VCPU SKU is item 568);
  * Halo today : listHaloBillingLines runid=<run> (the lines' haloqty per client and item), or --halo-current-csv for items HaloPSA has no SKU for.
Domains become Halo clients through listHaloCustomerMappings at the period's end (the nearest mapped ancestor domain wins), as HaloPSA does.

Outputs (in --out, default ./parity-<period>/): parity.csv (one row per client and comparison), parity.md (one table per client with sign-off columns),
unmapped.csv (domains with a licensing quantity and no client). Explanation codes for a non-zero delta, to be filled by hand in the sign-off:
CLASSIFIED, EXEMPTION, BASIS, ROUNDING, MAPPING_DIFF, HAND_ENTERED, PLUGIN_BUG, OTHER. Only ROUNDING (|delta| < 1) is suggested automatically.
"""
import argparse
import base64
import csv
import hashlib
import hmac
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from collections import defaultdict
from decimal import Decimal, ROUND_CEILING

CODES = ["CLASSIFIED", "EXEMPTION", "BASIS", "ROUNDING", "MAPPING_DIFF", "HAND_ENTERED", "PLUGIN_BUG", "OTHER"]

# label, licensing meters, Halo catalogue item, does HaloPSA compute it itself (SPLA_VCPU), SKU name to match in listHaloBillingQuantities (None = by item)
COMPARISONS = [
    {"label": "Windows vCPU (SKU 568)", "meters": ["spla.win.vcpu"], "item": 568, "halopsa": True},
    {"label": "RDS SAL (705)", "meters": ["spla.rds.sal"], "item": 705, "halopsa": False},
    {"label": "Office SAL (706)", "meters": ["spla.office.std.sal", "spla.office.pp.sal"], "item": 706, "halopsa": False},
]


# ---------------------------------------------------------------- API (read only)

class Api:
    def __init__(self, url, key, secret):
        self.url, self.key, self.secret = url, key, secret

    def call(self, command, **params):
        q = {"command": command, "response": "json", "apikey": self.key}
        q.update({k: str(v) for k, v in params.items() if v is not None})
        signed = "&".join("%s=%s" % (k, urllib.parse.quote(q[k], safe="").replace("+", "%20")) for k in sorted(q, key=str.lower))
        sig = base64.b64encode(hmac.new(self.secret.encode(), signed.lower().encode(), hashlib.sha1).digest()).decode()
        req = urllib.request.Request(self.url + "?" + signed + "&signature=" + urllib.parse.quote(sig, safe=""),
                                     headers={"User-Agent": "Mozilla/5.0 (licensing-parity read-only)"})
        with urllib.request.urlopen(req, timeout=120) as r:
            body = json.load(r)
        return next(iter(body.values()))

    def rows(self, command, **params):
        """All rows of a list command (pages of 500). A list response holds one array next to a count."""
        out, page = [], 1
        while True:
            resp = self.call(command, page=page, pagesize=500, **params)
            arrays = [v for v in resp.values() if isinstance(v, list)]
            got = arrays[0] if arrays else []
            out.extend(got)
            if len(got) < 500:
                return out
            page += 1


def load_credentials(env_file):
    names = {"url": ("CLOUDSTACK_API_URL", "CS_URL"), "key": ("CLOUDSTACK_API_KEY", "CS_API_KEY"), "secret": ("CLOUDSTACK_SECRET_KEY", "CS_SECRET_KEY")}
    env = dict(os.environ)
    if env_file and os.path.exists(os.path.expanduser(env_file)):
        for line in open(os.path.expanduser(env_file)):
            m = re.match(r"\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)=(.*)$", line)
            if m and not line.lstrip().startswith("#"):
                env.setdefault(m.group(1), m.group(2).strip().strip("'\""))
    out = {}
    for field, keys in names.items():
        out[field] = next((env[k] for k in keys if env.get(k)), None)
        if not out[field]:
            sys.exit("Missing %s (set one of %s or use --env-file)" % (field, ", ".join(keys)))
    return Api(out["url"], out["key"], out["secret"])


# ---------------------------------------------------------------- pure sheet logic

def dec(v):
    return Decimal(str(v)) if v not in (None, "") else Decimal(0)


def metered(raw, divisor):
    """DESIGN 9.2: divided by meter_divisor and rounded up (zero and below is zero)."""
    raw = dec(raw)
    if raw <= 0:
        return Decimal(0)
    return (raw / Decimal(max(int(divisor or 1), 1))).to_integral_value(rounding=ROUND_CEILING)


def period_end(period):
    m = re.fullmatch(r"halo:(\d{4})-(\d{2})", period)
    if not m:
        sys.exit("period must look like halo:2027-01")
    y, mo = int(m.group(1)), int(m.group(2))
    ny, nm = (y + 1, 1) if mo == 12 else (y, mo + 1)
    return "%04d-%02d-01" % (ny, nm), "%04d-%02d" % (y, mo)  # exclusive end (first of next month), yyyy-MM


def mapping_in_force(m, end_exclusive):
    """A domain-scope mapping that applies on the period's last day (valid_from <= last day < valid_to), not voided."""
    if m.get("voided") in (True, "true", "True") or m.get("scope") not in (None, "domain"):
        return False
    if str(m.get("state", "")).lower() in ("void", "voided"):
        return False
    last = day_before(end_exclusive)
    vf, vt = (m.get("validfrom") or "")[:10], (m.get("validto") or "")[:10]
    return (not vf or vf <= last) and (not vt or last < vt)


def day_before(d):
    import datetime
    return (datetime.date.fromisoformat(d) - datetime.timedelta(days=1)).isoformat()


def client_of(domain, domains_by_id, mapped):
    """Nearest mapped ancestor (the domain itself first). domains_by_id: id -> {name, path}; mapped: domain id -> (client id, client name, class)."""
    path = (domains_by_id.get(domain) or {}).get("path", "")
    best, best_len = None, -1
    for did, hit in mapped.items():
        p = (domains_by_id.get(did) or {}).get("path", "")
        if did == domain or (p and path and (path == p or path.startswith(p + "/"))):
            if len(p) > best_len:
                best, best_len = hit, len(p)
    return best


def licensing_by_domain(usage_rows, products):
    """{domain id: {meter: quantity}} from period usage rows (basis=bill). A product without a meter or divisor is skipped, as in read()."""
    by_product = {p["productkey"]: p for p in products if p.get("meterkey")}
    out = defaultdict(lambda: defaultdict(Decimal))
    for u in usage_rows:
        if not u.get("domainid"):
            continue  # the Austin-level total
        p = by_product.get(u.get("productkey"))
        if p is None:
            continue
        out[u["domainid"]][p["meterkey"]] += metered(u.get("quantity"), p.get("meterdivisor"))
    return out


def build_sheet(comparisons, lic_by_domain, domains_by_id, mapped, halopsa_qty, halo_current):
    """Rows per (client, comparison). halopsa_qty / halo_current: {(client id, item id): Decimal}. Returns (rows, unmapped)."""
    per_client = defaultdict(lambda: defaultdict(Decimal))
    names, classes, unmapped = {}, {}, []
    for domain, meters in lic_by_domain.items():
        hit = client_of(domain, domains_by_id, mapped)
        if hit is None:
            for meter, q in meters.items():
                if q:
                    unmapped.append({"domainid": domain, "domain": (domains_by_id.get(domain) or {}).get("name", ""), "meter": meter, "quantity": q})
            continue
        cid, cname, cls = hit
        names[cid], classes[cid] = cname, cls
        for meter, q in meters.items():
            per_client[cid][meter] += q
    clients = set(per_client) | {c for (c, _) in halopsa_qty} | {c for (c, _) in halo_current}
    rows = []
    for cid in sorted(clients, key=lambda c: (names.get(c, ""), c)):
        for cmp_ in comparisons:
            lic = sum((per_client[cid].get(m, Decimal(0)) for m in cmp_["meters"]), Decimal(0))
            hp = halopsa_qty.get((cid, cmp_["item"])) if cmp_["halopsa"] else None
            cur = halo_current.get((cid, cmp_["item"]))
            if lic == 0 and not hp and not cur:
                continue
            d_hp = lic - hp if hp is not None else None
            d_cur = lic - cur if cur is not None else None
            ref = d_hp if d_hp is not None else d_cur
            rows.append({
                "haloclientid": cid, "client": names.get(cid, ""), "serviceclass": classes.get(cid, ""), "comparison": cmp_["label"],
                "halopsa_spla_vcpu": hp, "licensing": lic, "halo_current": cur,
                "delta_vs_halopsa": d_hp, "delta_vs_halo_current": d_cur,
                "suggested_code": "ROUNDING" if ref is not None and ref != 0 and abs(ref) < 1 else "",
                "explanation": "", "signoff": "", "note": "",
            })
    return rows, unmapped


# ---------------------------------------------------------------- output

COLUMNS = ["haloclientid", "client", "serviceclass", "comparison", "halopsa_spla_vcpu", "licensing", "halo_current", "delta_vs_halopsa", "delta_vs_halo_current",
           "suggested_code", "explanation", "signoff", "note"]


def fmt(v):
    return "" if v is None else (format(v.normalize(), "f") if isinstance(v, Decimal) else str(v))


def write_outputs(out_dir, period, rows, unmapped, run_note):
    os.makedirs(out_dir, exist_ok=True)
    with open(os.path.join(out_dir, "parity.csv"), "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(COLUMNS)
        for r in rows:
            w.writerow([fmt(r[c]) for c in COLUMNS])
    with open(os.path.join(out_dir, "unmapped.csv"), "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["domainid", "domain", "meter", "quantity"])
        for u in unmapped:
            w.writerow([u["domainid"], u["domain"], u["meter"], fmt(u["quantity"])])
    by_client = defaultdict(list)
    for r in rows:
        by_client[(r["client"], r["haloclientid"])].append(r)
    with open(os.path.join(out_dir, "parity.md"), "w") as f:
        f.write("# Licensing parity %s\n\n%s\n\nRead only. Explanation codes: %s.\n\n" % (period, run_note, ", ".join(CODES)))
        for (name, cid), rs in sorted(by_client.items()):
            f.write("## %s (Halo client %s, %s)\n\n| Comparison | HaloPSA SPLA_VCPU | Licensing | Halo today | Δ vs HaloPSA | Δ vs Halo today | Code | Sign-off |\n|---|---|---|---|---|---|---|---|\n"
                    % (name or "?", cid, rs[0]["serviceclass"] or "class unknown"))
            for r in rs:
                f.write("| %s | %s | %s | %s | %s | %s | %s |  |\n" % (r["comparison"], fmt(r["halopsa_spla_vcpu"]) or "n/a", fmt(r["licensing"]), fmt(r["halo_current"]) or "n/a",
                                                                          fmt(r["delta_vs_halopsa"]) or "n/a", fmt(r["delta_vs_halo_current"]) or "n/a", r["suggested_code"]))
            f.write("\n")
        if unmapped:
            f.write("## Domains with a licensing quantity and no Halo client\n\n")
            for u in unmapped:
                f.write("- %s (%s): %s %s\n" % (u["domain"], u["domainid"], fmt(u["quantity"]), u["meter"]))


# ---------------------------------------------------------------- main

def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--period", required=True, help="halo:YYYY-MM")
    ap.add_argument("--run", help="HaloPSA billing run id to read the current quantities from (default: the newest monthly run of the period)")
    ap.add_argument("--env-file", default="~/Documents/austin-mcp-secrets/cloudstack.env")
    ap.add_argument("--out", help="output directory (default ./parity-<period>)")
    ap.add_argument("--halo-current-csv", help="optional csv haloclientid,item,quantity for items HaloPSA has no line for")
    a = ap.parse_args()
    end, ym = period_end(a.period)
    api = load_credentials(a.env_file)

    products = api.rows("listSplaProducts")
    usage = api.rows("listSplaUsage", period=a.period, basis="bill")
    lic = licensing_by_domain(usage, products)

    domains = {d["id"]: {"name": d.get("name"), "path": d.get("path", d.get("name", ""))} for d in api.rows("listDomains", listall="true", details="min")}
    mapped = {}
    for m in api.rows("listHaloCustomerMappings", state="all"):
        if m.get("domainid") and mapping_in_force(m, end):
            mapped[m["domainid"]] = (int(m["haloclientid"]), m.get("haloclientname", ""), m.get("serviceclass", ""))

    halopsa_qty = defaultdict(Decimal)
    for q in api.rows("listHaloBillingQuantities", period=ym):
        halopsa_qty[(int(q["haloclientid"]), int(q["haloitemid"]))] += dec(q.get("quantity"))
    run = a.run
    if not run:
        runs = [r for r in api.rows("listHaloBillingRuns", period=ym) if r.get("kind") == "monthly"]
        run = max(runs, key=lambda r: r.get("created", ""))["id"] if runs else None
    halo_current = defaultdict(Decimal)
    if run:
        for ln in api.rows("listHaloBillingLines", runid=run):
            if ln.get("haloitemid") not in (None, "") and ln.get("haloqty") not in (None, ""):
                halo_current[(int(ln["haloclientid"]), int(ln["haloitemid"]))] += dec(ln["haloqty"])
    if a.halo_current_csv:
        for r in csv.DictReader(open(os.path.expanduser(a.halo_current_csv))):
            halo_current[(int(r["haloclientid"]), int(r["item"]))] = dec(r["quantity"])

    rows, unmapped = build_sheet(COMPARISONS, lic, domains, mapped, halopsa_qty, halo_current)
    out_dir = a.out or "parity-%s" % a.period.replace("halo:", "")
    write_outputs(out_dir, a.period, rows, unmapped, "HaloPSA run: %s" % (run or "none found (Halo today is empty)"))
    print("%d row(s) for %d client(s), %d unmapped domain quantity(ies) -> %s" % (len(rows), len({r["haloclientid"] for r in rows}), len(unmapped), out_dir))


if __name__ == "__main__":
    main()
