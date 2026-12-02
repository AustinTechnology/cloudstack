#!/usr/bin/env python3
"""Builds the smoke SQL from the plugin's own statements (read from the Java constants, so the text under test is the text that ships).

    python3 db_smoke.py <java-source-root>  > smoke.sql

Scenario, against the real CloudStack table structures (cs-structure.sql, dumped --no-data from the lab) and the plugin's schema applied twice:
  1. READ_VMS returns the three seeded VMs with the right guest OS, category and details.
  2. UPSERT_VM_DAY twice in the same hour counts 1 hour; the next hour 2; a tick at hour 6 after hour 3 leaves a gap (samples 3, hours 4, gap 1).
  3. fillMissingDay copies a VM alive at 23:xx of the previous day, marks gap=1 and 24 hours, and copies its host row.
"""
import re
import sys

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import sql_audit  # noqa: E402


def lit(v):
    if v is None:
        return "NULL"
    if isinstance(v, int):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def bind(sql, values):
    parts = sql.split("?")
    assert len(parts) == len(values) + 1, (len(parts) - 1, len(values), sql[:80])
    return "".join(p + (lit(values[i]) if i < len(values) else "") for i, p in enumerate(parts))


def main():
    root = sys.argv[1]
    src = open(root + "/org/apache/cloudstack/licensing/engine/VmSampler.java").read()
    consts = sql_audit.constants(src)
    read_vms, upsert, host = consts["READ_VMS"], consts["UPSERT_VM_DAY"], consts["UPSERT_HOST_DAY"]
    ev = open(root + "/org/apache/cloudstack/licensing/engine/DayEvaluator.java").read()
    fills = [s for f, s in sql_audit.statements(root) if "DayEvaluator" in f or True]
    fill_vm = next(s for s in fills if s.startswith("INSERT INTO cloud.spla_vm_day") and "SELECT ?" in s)
    fill_host = next(s for s in fills if s.startswith("INSERT INTO cloud.spla_vm_host_day") and "SELECT ?" in s)

    out = ["SET sql_mode = '';", "SET foreign_key_checks = 0;", "USE cloud;"]
    out += [
        "INSERT INTO guest_os_category (id, name) VALUES (1, 'Windows'), (2, 'Ubuntu');",
        "INSERT INTO guest_os (id, uuid, category_id, name, display_name) VALUES (1, 'g1', 1, 'w', 'Windows Server 2022 (64-bit)'), (2, 'g2', 2, 'u', 'Other Ubuntu (64-bit)');",
        "INSERT INTO service_offering (id, cpu, uuid, name) VALUES (1, 4, 's1', 'fixed'), (2, NULL, 's2', 'flex');",
        "INSERT INTO vm_instance (id, uuid, name, instance_name, type, state, domain_id, account_id, guest_os_id, service_offering_id, host_id, removed) VALUES "
        "(1, 'v1', 'WIN1', 'i-1', 'User', 'Running', 5, 9, 1, 1, 11, NULL), (2, 'v2', 'ADOPT1', 'i-2', 'User', 'Stopped', 5, 9, 2, 2, NULL, NULL), "
        "(3, 'v3', 'GONE', 'i-3', 'User', 'Expunging', 5, 9, 1, 1, NULL, NULL), (4, 'v4', 'SYS', 's-4', 'ConsoleProxy', 'Running', 1, 1, 1, 1, 11, NULL);",
        "INSERT INTO vm_instance_details (vm_id, name, value) VALUES (2, 'cpuNumber', '6'), (2, 'External:adopt_manifest_json', '{\"cpus\": 3}'), (1, 'halo.billing.spla', 'true');",
        "SELECT 'READ_VMS' AS test, COUNT(*) AS rows_returned FROM (" + read_vms + ") t;",
        read_vms + " ORDER BY v.id;",
    ]
    t = "2027-01-10 %s"
    vals = lambda hour, st: ["2027-01-10", 1, "v1", "WIN1", 5, 9, 1, "windows_server", "guest_os", None, 4, "offering", 1 if st == "Running" else 0, t % hour, t % hour, st]
    out.append("-- same hour twice, then the next hour")
    for hour in ("03:05:00", "03:50:00", "04:02:00"):
        out.append(bind(upsert, vals(hour, "Running")) + ";")
    out.append("SELECT 'after hours 3,3,4' AS test, samples, running_samples, hours, gap FROM spla_vm_day WHERE vm_id = 1;")
    out.append(bind(upsert, vals("06:10:00", "Stopped")) + ";")
    out.append("SELECT 'after hour 6 (stopped)' AS test, samples, running_samples, hours, gap, state_at_last FROM spla_vm_day WHERE vm_id = 1;")
    for hour in ("03:05:00", "03:50:00", "04:02:00"):
        out.append(bind(host, ["2027-01-10", 1, 11, t % hour]) + ";")
    out.append("SELECT 'host rows' AS test, samples FROM spla_vm_host_day WHERE vm_id = 1;")
    out.append("-- a VM alive at 23:xx of the previous day, a day with no samples")
    out.append(bind(upsert, ["2027-01-11", 2, "v2", "ADOPT1", 5, 9, 2, "unknown", "guest_os_generic", None, 6, "detail", 1, "2027-01-11 22:00:00", "2027-01-11 22:00:00", "Running"]) + ";")
    out.append(bind(upsert, ["2027-01-11", 2, "v2", "ADOPT1", 5, 9, 2, "unknown", "guest_os_generic", None, 6, "detail", 1, "2027-01-11 23:10:00", "2027-01-11 23:10:00", "Running"]) + ";")
    out.append(bind(host, ["2027-01-11", 2, 12, "2027-01-11 23:10:00"]) + ";")
    out.append(bind(fill_vm, ["2027-01-12", "2027-01-12", "2027-01-12", "2027-01-11"]) + ";")
    out.append(bind(fill_host, ["2027-01-12", "2027-01-12", "2027-01-12", "2027-01-11"]) + ";")
    out.append("SELECT 'filled day' AS test, day, vm_id, samples, running_samples, hours, gap, first_sample, last_sample FROM spla_vm_day WHERE day = '2027-01-12';")
    out.append("SELECT 'filled host' AS test, day, vm_id, host_id, samples FROM spla_vm_host_day WHERE day = '2027-01-12';")
    print("\n".join(out))


if __name__ == "__main__":
    main()
