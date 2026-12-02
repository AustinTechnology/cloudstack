#!/usr/bin/env python3
"""Licensing SQL audit helper: extracts every SQL statement the plugin sends through LicensingDb and writes an EXPLAIN script.

    python3 sql_audit.py <java-source-root> > explain.sql          # one EXPLAIN per statement, ? replaced by a typed literal
    python3 sql_audit.py <java-source-root> --list                  # the statements themselves

Run the output against a disposable MariaDB 10.11 that has the plugin's schema files applied and the real CloudStack table structures loaded (dumped
with --no-data from the lab). Statements built with a StringBuilder (list filters) are listed in audit_extra.sql by hand.
A statement the tool cannot resolve (a non-constant fragment) is reported on stderr and skipped, never guessed.
"""
import os
import re
import sys

CALL = re.compile(r"LicensingDb\.(?:query|queryOne|update|insert)\((?:c,\s*)?")
CONST = re.compile(r'(?:private|public|protected)?\s*static\s+final\s+String\s+(\w+)\s*=\s*((?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+);', re.S)
LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')


def unescape(s):
    return s.replace('\\"', '"').replace("\\n", "\n").replace("\\\\", "\\")


def constants(src):
    out = {}
    for m in CONST.finditer(src):
        out[m.group(1)] = "".join(unescape(x) for x in LIT.findall(m.group(2)))
    return out


def read_chain(src, i, consts):
    """Reads a string-concatenation chain starting at src[i]; returns (sql, end) or (None, end) when a fragment is not a constant."""
    parts = []
    n = len(src)
    ok = True
    while i < n:
        while i < n and src[i].isspace():
            i += 1
        if src[i] == '"':
            m = LIT.match(src, i)
            assert m is not None
            parts.append(unescape(m.group(1)))
            i = m.end()
        elif src[i].isalpha() or src[i] == "_":
            j = i
            while j < n and (src[j].isalnum() or src[j] == "_"):
                j += 1
            name = src[i:j]
            if name in consts:
                parts.append(consts[name])
            else:
                ok = False
            i = j
            if j < n and src[j] == "(":  # a method call such as countSql(type): not a constant fragment
                ok = False
                return None, i
        else:
            return None, i
        while i < n and src[i].isspace():
            i += 1
        if i < n and src[i] == "+":
            i += 1
            continue
        break
    return ("".join(parts) if ok else None), i


def statements(root):
    found = []
    for d, _, fs in os.walk(root):
        for f in sorted(fs):
            if not f.endswith(".java") or "/test/" in d:
                continue
            p = os.path.join(d, f)
            src = open(p).read()
            consts = constants(src)
            for m in CALL.finditer(src):
                sql, _ = read_chain(src, m.end(), consts)
                if sql is None or not re.match(r"\s*(SELECT|INSERT|UPDATE|DELETE)", sql, re.I):
                    print("# skipped (not a constant chain): %s near offset %d" % (p, m.start()), file=sys.stderr)
                    continue
                found.append((f, sql))
            # statements returned by a helper that builds them (LimitServiceImpl.countSql): every "return <chain>;" that is a SELECT
            for m in re.finditer(r"return\s+(\"SELECT[^;]*);", src):
                sql, _ = read_chain(src, m.start(1), consts)
                if sql:
                    found.append((f, sql))
    seen, out = set(), []
    for f, s in found:
        k = " ".join(s.split())
        if k not in seen:
            seen.add(k)
            out.append((f, k))
    return out


STRING_COLS = re.compile(r"(product_key|scope|os_class|os_source|unit_kind|unit_label|family|edition|basis|exempt|vm_state|day_weighting|vm_uuid|vm_name|resource_type|resource_uuid|event_type|carrier_id|destination|alias|sip_user|uuid|name|key|stream|type|kind|state|resource|subject|_enc|description|number|path|url|username|account_ref|reason|event|mode|steps|request|result|error|version|health|vendor_ref|cursor|tls|activation)", re.I)
DATE_COLS = re.compile(r"(^day$|sa_end_date|valid_|created|started|ended|period_|voided$|removed|last_|_at$|running_since|watchdog|setup_started)", re.I)


def literal_for_column(col):
    """A value of the column's kind, so MariaDB can use the index (comparing a varchar with 1 forces a conversion and a scan)."""
    if DATE_COLS.search(col):
        return "'2026-12-01 00:00:00'"
    if STRING_COLS.search(col):
        return "'x'"
    return "1"


def fill(sql):
    """Replaces every question mark with a typed literal: INSERT columns by position, comparisons by the column on the left."""
    cols = []
    m = re.match(r"\s*INSERT\s+INTO\s+\S+\s*\(([^)]*)\)", sql, re.I)
    if m and re.search(r"\bVALUES\b", sql, re.I):
        cols = [c.strip() for c in m.group(1).split(",")]
    out, ins, last = [], 0, 0
    for q in re.finditer(r"\?", sql):
        look = sql[max(0, q.start() - 60):q.start()]
        ahead = sql[q.start():q.start() + 40]
        left = re.search(r"([A-Za-z_][\w\.]*)\s*(?:=|<=>|<=|>=|<|>|LIKE|!=)\s*\(?\s*$", look, re.I)
        if re.search(r"(TIMESTAMP\(|SELECT)\s*$", look, re.I):  # INSERT ... SELECT ?: the day being copied to
            lit = "'2026-12-01'"
        elif ins < len(cols):  # INSERT: the first question marks are the column values, in order
            lit = literal_for_column(cols[ins])
            ins += 1
        elif left:
            lit = literal_for_column(left.group(1).split(".")[-1])
        elif re.match(r"\?\s+LIKE\s+CONCAT", ahead, re.I):
            lit = "'x'"
        else:
            lit = "1"
        out.append(sql[last:q.start()])
        out.append(lit)
        last = q.end()
    out.append(sql[last:])
    return "".join(out)


def main():
    root = sys.argv[1]
    listing = "--list" in sys.argv
    for f, sql in statements(root):
        if listing:
            print("-- %s\n%s;\n" % (f, sql))
        else:
            print("-- %s\nEXPLAIN %s;\n" % (f, fill(sql)))


if __name__ == "__main__":
    main()
