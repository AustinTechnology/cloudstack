#!/usr/bin/env python3
"""Report lane smoke SQL, built from the lane's own statements (ReportStore, ReportFrozenPeriods, ReportDueAlert, ClientResolver constants), so the text under
test is the text that ships.

    python3 report_smoke.py <java-source-root> > smoke.sql

Run it against the disposable MariaDB of report_db_check.sh (real CloudStack table structures, the plugin's five schema files, halo_customer_mapping from
HaloPSA's schema, and a stand-in spla_bill_snapshot with the columns of DESIGN 9.2). Every check prints ok or FAIL; the wrapper counts FAIL.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sql_audit  # noqa: E402


def lit(v):
    if v is None:
        return "NULL"
    if isinstance(v, bytes):
        return "X'" + v.hex() + "'"
    if isinstance(v, (int, float)):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def bind(sql, values):
    parts = sql.split("?")
    assert len(parts) == len(values) + 1, (len(parts) - 1, len(values), sql[:90])
    return "".join(p + (lit(values[i]) if i < len(values) else "") for i, p in enumerate(parts))


def consts(root, name):
    return sql_audit.constants(open(os.path.join(root, "org/apache/cloudstack/licensing/report", name)).read())


def main():
    root = sys.argv[1]
    store = consts(root, "ReportStore.java")
    frozen = consts(root, "ReportFrozenPeriods.java")
    due = consts(root, "ReportDueAlert.java")
    clients = consts(root, "ClientResolver.java")
    out = ["SET sql_mode=''; USE cloud;"]

    def run(sql, *values):
        out.append(bind(sql, list(values)) + ";")

    def check(name, cond_sql):
        out.append("SELECT '%s' AS check_name, IF((%s), 'ok', 'FAIL') AS result;" % (name, cond_sql))

    # seed: a product with a meter, an exemption and a declaration, three counted days (one gap-filled), a final-able period
    out.append("INSERT INTO spla_product (uuid, product_key, version, name, family, unit, basis, assign_scope, meter_key, valid_from, created) VALUES ('p1','sql.std.core',2,'SQL','sql','core','declared_qty','vm,domain','spla.sql.std.pack2','2026-11-01',NOW());")
    out.append("INSERT INTO spla_assignment (uuid, product_key, scope, domain_id, report, bill, reason, agreement_ref, sa_end_date, valid_from, created) VALUES ('a1','win.vm.core2','domain',1,0,0,'internal','EA-1',NULL,'2026-01-01',NOW());")
    out.append("INSERT INTO spla_assignment (uuid, product_key, scope, domain_id, quantity, reason, valid_from, created) VALUES ('a2','sql.std.sal','domain',2,5,'declared','2026-01-01',NOW());")
    out.append("INSERT INTO spla_assignment (uuid, product_key, scope, domain_id, report, bill, reason, sa_end_date, valid_from, created) VALUES ('a3','win.vm.core2','domain',3,0,0,'byol_lm','2026-10-31','2026-01-01',NOW());")
    out.append("INSERT INTO spla_day (day, closed, gap_filled, evaluated) VALUES ('2026-11-29',1,0,'2026-11-30 01:00:00'),('2026-11-30',1,1,'2026-12-01 01:00:00'),('2026-12-01',0,0,'2026-12-01 02:00:00');")
    out.append("INSERT INTO halo_customer_mapping (uuid, halo_client_id, halo_client_name, scope, domain_id, service_class, valid_from, created) VALUES ('m1',501,'Acme','domain',10,'customer','2026-01-01',NOW()),('m2',502,'Gone','domain',11,'internal','2026-01-01',NOW());")
    out.append("INSERT INTO halo_customer_mapping (uuid, halo_client_id, halo_client_name, scope, domain_id, service_class, valid_from, created, voided) VALUES ('m3',503,'Voided','domain',12,'customer','2026-01-01',NOW(),1);")
    out.append("INSERT INTO spla_history (uuid, resource_type, resource_uuid, event_type, description, created) VALUES ('h1','report','halo:2026-11','SPLA.REPORT.ALERT','halo:2026-11 overdue (due 2026-12-10 AWST)',NOW());")

    # draft: insert, read back, lock, lines, rebuild
    run(store["INSERT_REPORT"], "r1", "halo:2026-11", "2026-11-01", "2026-12-01", "2026-12-02 00:00:00", 2, '{"sql.std.core":2}', "[]")
    check("draft row exists", "(SELECT COUNT(*) FROM spla_report WHERE uuid = 'r1' AND state = 'draft') = 1")
    run(store["SELECT_BY_UUID"], "r1")
    run(store["SELECT_ALL"])
    run(store["LOCK_BY_PERIOD"], "halo:2026-11")
    run(store["INSERT_LINE"], 1, "customer", "sql.std.core", 2, "SQL", "PN", "core", 501, "Acme", "10", 12.5, 3, "any_day basis", None, None)
    run(store["INSERT_LINE"], 1, "adjustment", "sql.std.core", 2, "SQL", "PN", "core", 501, "Acme", "10", -4, 0, "late proof", "halo:2026-10", None)
    check("two lines counted", "(SELECT n FROM (%s) c WHERE report_id = 1) = 2" % store["COUNT_LINES"])
    run(store["SELECT_LINES"], 1)
    run(store["UPDATE_DRAFT"], "2026-12-02 01:00:00", 2, '{"sql.std.core":2}', "[]", 1)
    run(store["DELETE_LINES"], 1)
    check("rebuild removed the lines", "(SELECT COUNT(*) FROM spla_report_line WHERE report_id = 1) = 0")
    run(store["INSERT_LINE"], 1, "customer", "sql.std.core", 2, "SQL", "PN", "core", 501, "Acme", "10", 12.5, 3, "any_day basis", None, None)

    # adjustments
    run(store["INSERT_ADJUSTMENT"], "j1", "halo:2026-11", "halo:2026-10", "sql.std.core", 10, -4, "late BYOL proof", "2026-12-02 00:30:00", 2)
    run(store["SELECT_ADJUSTMENTS"], "halo:2026-11")
    check("adjustment stats", "(SELECT n FROM (%s) s WHERE period_key = 'halo:2026-11') = 1" % store["ADJUSTMENT_STATS"])

    # exemptions of November: the internal exemption and not the declaration; the SA that ended in October is returned (the Java side filters it by date)
    check("exemptions of the period", "(SELECT COUNT(*) FROM (%s) e) = 2" % bind(store["SELECT_EXEMPTIONS"], ["2026-12-01", "2026-11-01"]))
    run(store["SELECT_EXEMPTIONS"], "2026-12-01", "2026-11-01")
    run(store["SELECT_DAYS"], "2026-11-01", "2026-12-01")
    check("data months", "(SELECT COUNT(*) FROM (%s) m WHERE ym = '2026-11') = 1" % store["SELECT_DATA_MONTHS"].rstrip(";"))

    # nothing frozen yet
    check("not frozen while draft", "(SELECT COUNT(*) FROM (%s) f) = 0" % bind(frozen["FINAL_FOR_PERIOD"], ["halo:2026-11"]))

    # finalise: one winner, the second attempt and a rebuild of a final report change no row
    run(store["FINALISE"], "2026-12-02 02:00:00", 2, "ab" * 32, b"PK\x03\x04", 1)
    out.append("SELECT 'finalise changed one row' AS check_name, IF(ROW_COUNT() = 1, 'ok', 'FAIL') AS result;")
    run(store["FINALISE"], "2026-12-02 02:00:01", 3, "cd" * 32, b"PK", 1)
    out.append("SELECT 'second finalise changed nothing' AS check_name, IF(ROW_COUNT() = 0, 'ok', 'FAIL') AS result;")
    run(store["UPDATE_DRAFT"], "2026-12-02 03:00:00", 2, "{}", "[]", 1)
    out.append("SELECT 'rebuild of a final report changed nothing' AS check_name, IF(ROW_COUNT() = 0, 'ok', 'FAIL') AS result;")
    check("zip stored", "(%s) IS NOT NULL" % bind(store["SELECT_ZIP"], [1]))
    check("final freezes the period", "(SELECT COUNT(*) FROM (%s) f) = 1" % bind(frozen["FINAL_FOR_PERIOD"], ["halo:2026-11"]))
    check("final versions readable", "(SELECT COUNT(*) FROM (%s) v WHERE catalogue_versions_json LIKE '%%sql.std.core%%') = 1" % frozen["FINAL_VERSIONS"].rstrip(";"))

    # the bill side (stand-in table with the DESIGN 9.2 columns)
    check("bill table seen", "(SELECT n FROM (%s) t) = 1" % frozen["BILL_TABLE"].rstrip(";"))
    check("no bill freeze before an applied snapshot", "(SELECT COUNT(*) FROM (%s) b) = 0" % bind(frozen["BILL_APPLIED"], ["halo:2026-12"]))
    out.append("INSERT INTO spla_bill_snapshot (snapshot_key, period_key, domain_id, meter_key, quantity, state, created, run_uuid) VALUES ('s1','halo:2026-12',10,'spla.sql.std.pack2',6,'applied',NOW(),'run1'),('s2','halo:2027-01',10,'spla.sql.std.pack2',6,'previewed',NOW(),'run2');")
    check("applied snapshot freezes", "(SELECT COUNT(*) FROM (%s) b) = 1" % bind(frozen["BILL_APPLIED"], ["halo:2026-12"]))
    check("a previewed one does not", "(SELECT COUNT(*) FROM (%s) b) = 0" % bind(frozen["BILL_APPLIED"], ["halo:2027-01"]))
    check("product window with its meter", "(SELECT COUNT(*) FROM (%s) w WHERE meter_key = 'spla.sql.std.pack2') = 1" % bind(frozen["PRODUCT_WINDOW"], ["sql.std.core", 2]))
    check("applied periods of the meter", "(SELECT COUNT(*) FROM (%s) m) = 1" % bind(frozen["BILL_PERIODS_OF_METER"], ["spla.sql.std.pack2"]))

    # the due-day alert history and the Halo mapping read
    check("alert already recorded", "(SELECT COUNT(*) FROM (%s) a) = 1" % bind(due["ALERTED"], ["halo:2026-11", "halo:2026-11 overdue (due 2026-12-10 AWST)"]))
    check("mapping table seen", "(SELECT n FROM (%s) t) = 1" % clients["MAPPING_TABLE"].rstrip(";"))
    check("mapping rows: voided one is left out", "(SELECT COUNT(*) FROM (%s) m) = 2" % clients["MAPPINGS"].rstrip(";"))
    print("\n".join(out))


if __name__ == "__main__":
    main()
