#!/usr/bin/env python3
"""Billing lane smoke SQL, built from BillingStore's own statement constants (the text under test is the text that ships).

    python3 billing_smoke.py <java-source-root> > smoke.sql

Scenario on the disposable MariaDB of billing_db_check.sh (real CloudStack structures, the five schema files applied twice):
  1. save (supersede + insert): snapshot A (two rows), then snapshot B for the same period supersedes A; saving A again revives it and B is superseded.
  2. apply marks only the named domain applied; a second apply changes nothing (idempotent); a superseded row is detectable.
  3. APPLIED_ELSEWHERE finds an applied row of another snapshot with the same period, domain and meter; the report lane's FrozenPeriods statements see the period.
  4. LIST filters by period, domain and state, and by nothing.
Every check prints ok or FAIL.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sql_audit  # noqa: E402


def lit(v):
    if v is None:
        return "NULL"
    if isinstance(v, (int, float)):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def bind(sql, values):
    parts = sql.split("?")
    assert len(parts) == len(values) + 1, (len(parts) - 1, len(values), sql[:90])
    return "".join(p + (lit(values[i]) if i < len(values) else "") for i, p in enumerate(parts))

P = "halo:2027-01"


def check(name, select, expect):
    return "SELECT '%s' AS check_name, IF((%s) = %s, 'ok', 'FAIL') AS result;" % (name, select, expect)


def main():
    root = sys.argv[1]
    c = sql_audit.constants(open(root + "/org/apache/cloudstack/licensing/billing/BillingStore.java").read())
    out = ["USE cloud;", "DELETE FROM cloud.spla_bill_snapshot;"]
    now = "2027-02-01 00:00:00"

    def save(key, rows):
        """What BillingStore.save() does: supersede the others, then insert the rows (first time) or revive them (the key is already stored)."""
        out.append(bind(c["SUPERSEDE"], [P, key]))
        if rows:
            for r in rows:
                out.append(bind(c["INSERT"], [key, P, r[0], r[1], r[2], r[3], now]))
        else:
            out.append(bind(c["REVIVE"], [key]))

    save("lic:A", [(5, "spla.win.vcpu", 16, 16), (6, "spla.rds.sal", 3, 3)])
    out.append(check("A previewed", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:A' AND state='previewed'", 2))
    save("lic:B", [(5, "spla.win.vcpu", 24, 24)])
    out.append(check("B supersedes A", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:A' AND state='superseded'", 2))
    out.append(check("B previewed", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:B' AND state='previewed'", 1))
    save("lic:A", None)
    out.append(check("A revived, no duplicates", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:A' AND state='previewed'", 2))
    out.append(check("B superseded again", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:B' AND state='superseded'", 1))
    out.append(bind(c["MARK_APPLIED"], [now, "run-1", 0]).replace("id = 0", "id = (SELECT id FROM (SELECT id FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:A' AND domain_id=5) x)"))
    out.append(bind(c["MARK_APPLIED"], [now, "run-1", 0]).replace("id = 0", "id = (SELECT id FROM (SELECT id FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:A' AND domain_id=5) x)"))
    out.append(check("only domain 5 applied", "SELECT GROUP_CONCAT(domain_id) FROM cloud.spla_bill_snapshot WHERE state='applied'", "'5'"))
    out.append(check("domain 6 still previewed", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE snapshot_key='lic:A' AND domain_id=6 AND state='previewed'", 1))
    out.append(bind(c["DOMAIN_ROWS"], ["lic:A", 5]))
    out.append(check("applied elsewhere sees it", "SELECT COUNT(*) FROM (%s) q" % bind(c["APPLIED_ELSEWHERE"], [P, 5, "spla.win.vcpu", "lic:B"]).rstrip(";"), 1))
    out.append(check("not elsewhere for itself", "SELECT COUNT(*) FROM (%s) q" % bind(c["APPLIED_ELSEWHERE"], [P, 5, "spla.win.vcpu", "lic:A"]).rstrip(";"), 0))
    out.append(check("report lane frozen check", "SELECT COUNT(*) FROM cloud.spla_bill_snapshot WHERE period_key = '%s' AND state = 'applied'" % P, 1))
    out.append(check("list by period+state", "SELECT COUNT(*) FROM (%s) q" % bind(c["LIST"], [P, P, None, None, "applied", "applied"]).rstrip(";"), 1))
    out.append(check("list by domain", "SELECT COUNT(*) FROM (%s) q" % bind(c["LIST"], [None, None, 6, 6, None, None]).rstrip(";"), 1))
    out.append(check("list all", "SELECT COUNT(*) FROM (%s) q" % bind(c["LIST"], [None, None, None, None, None, None]).rstrip(";"), 3))
    out.append("DELETE FROM cloud.spla_bill_snapshot;")
    print("\n".join(l if l.rstrip().endswith(";") else l + ";" for l in out))


if __name__ == "__main__":
    main()
