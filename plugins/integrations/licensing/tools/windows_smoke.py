#!/usr/bin/env python3
"""Windows lane smoke SQL, built from the lane's own statement constants (the text under test is the text that ships).

    python3 windows_smoke.py <java-source-root> > smoke.sql

Run against a disposable MariaDB 10.11 holding the REAL CloudStack table structures (vm_instance, guest_os, guest_os_category, host, cluster, ...) and the plugin's
schema applied. Every check row is `test, got, expect`; db_check_windows.sh fails the run when got differs from expect.
"""
import re
import sys

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import sql_audit  # noqa: E402

W = "/org/apache/cloudstack/licensing/windows/"


def consts(root, name):
    return sql_audit.constants(open(root + W + name + ".java").read())


def lit(v):
    if v is None:
        return "NULL"
    if isinstance(v, int):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def bind(sql, values):
    parts = sql.split("?")
    assert len(parts) == len(values) + 1, (len(parts) - 1, len(values), sql[:90])
    return "".join(p + (lit(values[i]) if i < len(values) else "") for i, p in enumerate(parts))


def check(name, sql, expect):
    return "SELECT '%s' AS test, IFNULL(GROUP_CONCAT(v ORDER BY v SEPARATOR ','), '') AS got, '%s' AS expect FROM (%s) t;" % (name, expect, sql)


def main():
    root = sys.argv[1]
    vc, hp, al, vw, rv = (consts(root, n) for n in ("VmClassStore", "HostProfileStore", "WindowsAlertEvaluator", "WindowsViews", "WindowsReevaluator"))
    D = "2027-01-10"
    o = ["SET sql_mode = '';", "SET foreign_key_checks = 0;", "USE cloud;"]
    o += [
        "INSERT INTO cluster (id, uuid, name, pod_id, data_center_id) VALUES (1, 'c1', 'P2-Cluster01', 1, 1), (2, 'c2', 'ATCLU01', 1, 1);",
        "INSERT INTO host (id, uuid, name, type, hypervisor_type, status, cluster_id, data_center_id, removed) VALUES "
        "(11, 'h11', 'athvh08', 'Routing', 'External', 'Up', 2, 1, NULL), (12, 'h12', 'p2-hv07', 'Routing', 'External', 'Up', 1, 1, NULL), "
        "(13, 'h13', 'gone', 'Routing', 'KVM', 'Up', 1, 1, '2026-12-01 00:00:00'), (14, 'h14', 'ssvm', 'SecondaryStorageVM', 'KVM', 'Up', 1, 1, NULL);",
        "INSERT INTO guest_os_category (id, name) VALUES (1, 'Windows'), (2, 'Ubuntu');",
        "INSERT INTO guest_os (id, uuid, category_id, name, display_name) VALUES (1, 'g1', 1, 'w', 'Windows Server 2022 (64-bit)'), (2, 'g2', 2, 'u', 'Other Ubuntu (64-bit)');",
        "INSERT INTO vm_instance_details (vm_id, name, value) VALUES (2, 'halo.billing.spla', 'false');",
    ]
    vmday = ("INSERT INTO spla_vm_day (day, vm_id, vm_uuid, vm_name, domain_id, guest_os_id, os_class, os_source, vcpu, vcpu_source, samples, running_samples, hours, gap, first_sample, last_sample, state_at_last) "
             "VALUES ('%s', %d, 'v%d', '%s', %d, %d, '%s', 'guest_os', %d, 'offering', 24, 24, 24, 0, '%s 00:00:00', '%s 23:00:00', 'Running');")
    for vm, name, dom, os_, cls, cpu in [(1, "WIN1", 5, 1, "windows_server", 4), (2, "WIN2", 5, 1, "windows_server", 4), (3, "UNK1", 5, 2, "unknown", 2),
                                         (4, "ROOTUNK", 1, 2, "unknown", 2), (5, "LIN1", 5, 2, "linux", 2)]:
        o.append(vmday % (D, vm, vm, name, dom, os_, cls, cpu, D, D))
    o.append("INSERT INTO spla_vm_host_day (day, vm_id, host_id, samples, last_sample) VALUES ('%s',1,11,24,'%s 23:00:00'),('%s',2,12,24,'%s 23:00:00'),('%s',5,12,24,'%s 23:00:00');" % ((D,) * 6))

    o.append("-- host profiles")
    o.append(bind(hp["INSERT"], ["p1", 12, 2, 8, "none", "RECON 3", "2027-01-01", None, "2027-01-01 00:00:00", 1]) + ";")
    o.append(check("profiles in force", "SELECT host_id AS v FROM (" + bind(hp["IN_FORCE"], [D, D]) + ") q", "12"))
    o.append(check("alert: hosts without profile", "SELECT host_name AS v FROM (" + bind(al["HOSTS_WITHOUT_PROFILE"], [D, D, D]) + ") q", "athvh08"))
    o.append(check("alert: unknown OS outside ROOT", "SELECT vm_name AS v FROM (" + bind(al["UNKNOWN_OS_VMS"], [D, 1]) + ") q", "UNK1"))
    o.append(bind(hp["INSERT"], ["p2", 11, 2, 16, "none", None, "2027-01-05", None, "2027-01-01 00:00:00", 1]) + ";")
    o.append(check("alert: all hosts profiled", "SELECT host_name AS v FROM (" + bind(al["HOSTS_WITHOUT_PROFILE"], [D, D, D]) + ") q", ""))
    o.append(bind(hp["END"], ["2027-01-08", 1, 2]) + ";")
    o.append(check("profile ended before the day -> host unprofiled again", "SELECT host_name AS v FROM (" + bind(al["HOSTS_WITHOUT_PROFILE"], [D, D, D]) + ") q", "athvh08"))
    o.append(bind(hp["WITHDRAW"], ["2027-01-02 00:00:00", 1, 1]) + ";")
    o.append(check("withdrawn profile is not in force", "SELECT host_id AS v FROM (" + bind(hp["IN_FORCE"], [D, D]) + ") q", ""))
    o.append(check("profiles by host (live rows)", "SELECT id AS v FROM (" + bind(hp["BY_HOST"], [11]) + ") q", "2"))

    o.append("-- class overrides and re-classification")
    o.append(bind(vc["INSERT"], ["k1", 3, "windows_server", "licensed by hand", "2027-01-09", None, "2027-01-09 00:00:00", 1]) + ";")
    o.append(check("override in force", "SELECT os_class AS v FROM (" + bind(vc["IN_FORCE"], [D, D]) + ") q WHERE vm_id = 3", "windows_server"))
    o.append(check("override not yet in force the day before", "SELECT os_class AS v FROM (" + bind(vc["IN_FORCE"], ["2027-01-08", "2027-01-08"]) + ") q", ""))
    o.append(check("VM days with guest OS text", "SELECT CONCAT(os_name, '|', os_category) AS v FROM (" + bind(rv["VM_DAYS"], [3, "2027-01-01", "2027-01-31"]) + ") q", "Other Ubuntu (64-bit)|Ubuntu"))
    o.append(check("halo detail read", "SELECT value AS v FROM (" + bind(rv["HALO_DETAIL"], [2]) + ") q", "false"))
    o.append(bind(rv["SET_CLASS"], ["windows_server", "override", None, 3, D]) + ";")
    o.append(check("class rewritten", "SELECT os_class AS v FROM spla_vm_day WHERE vm_id = 3 AND day = '%s'" % D, "windows_server"))
    o.append(check("alert: VM no longer unknown", "SELECT vm_name AS v FROM (" + bind(al["UNKNOWN_OS_VMS"], [D, 1]) + ") q", ""))
    o.append(bind(vc["END"], [D, 1, 1]) + ";")
    o.append(check("ended override is out of force", "SELECT os_class AS v FROM (" + bind(vc["IN_FORCE"], [D, D]) + ") q", ""))
    o.append(check("override rows by VM", "SELECT id AS v FROM (" + bind(vc["BY_VM"], [3]) + ") q", "1"))
    o.append(check("evaluated days", "SELECT day AS v FROM (" + bind(rv["EVALUATED_DAYS"], ["2027-01-01", "2027-01-31"]) + ") q", ""))

    o.append("-- Instances and Hosts views")
    o.append("INSERT INTO spla_unit_day (day, product_key, product_version, domain_id, unit_kind, unit_id, unit_label, quantity, report_qty, bill_qty, exceptions_json, evaluated) VALUES "
             "('%s','win.vm.vcpu',1,5,'vm',1,'WIN1',8,8,8,NULL,'%s 23:00:00'), ('%s','win.vm.vcpu',1,5,'vm',3,'UNK1',0,0,0,'[{\"code\":\"unknown_os\",\"detail\":\"UNK1\"}]','%s 23:00:00'), "
             "('%s','win.dc.core',1,NULL,'host',12,'host#12',16,16,16,NULL,'%s 23:00:00');" % ((D,) * 6))
    o.append("INSERT INTO spla_day (day, closed, gap_filled, vm_count, unit_count, evaluated) VALUES ('%s', 1, 0, 5, 3, '%s 23:00:00');" % (D, D))
    o.append("INSERT INTO spla_assignment (uuid, product_key, scope, vm_id, domain_id, report, bill, reason, valid_from, created) VALUES "
             "('a1','win.vm.vcpu','vm',2,5,0,0,'byol_lm','2027-01-01','2027-01-01 00:00:00'), ('a2','sql.std.core','vm',1,5,1,1,'declared','2027-01-01','2027-01-01 00:00:00');")
    o.append(check("latest sampled day", "SELECT d AS v FROM (" + vw["LATEST_VM_DAY"] + ") q", D))
    o.append(check("latest closed day", "SELECT d AS v FROM (" + vw["LATEST_CLOSED_DAY"] + ") q", D))
    o.append(check("VM rows", "SELECT vm_name AS v FROM (" + bind(vw["VM_ROWS"], [D]) + ") q", "LIN1,ROOTUNK,UNK1,WIN1,WIN2"))
    o.append(check("VM units", "SELECT CONCAT(unit_id, ':', product_key, ':', CAST(quantity AS DOUBLE)) AS v FROM (" + bind(vw["VM_UNITS"], [D]) + ") q", "1:win.vm.vcpu:8,3:win.vm.vcpu:0"))
    o.append(check("VM exemptions skip declarations", "SELECT CONCAT(vm_id, ':', reason) AS v FROM (" + bind(vw["VM_EXEMPTIONS"], [D, D]) + ") q", "2:byol_lm"))
    o.append(check("hosts: Routing, not removed", "SELECT CONCAT(host_name, '@', IFNULL(cluster_name, '-')) AS v FROM (" + vw["HOSTS"] + ") q", "athvh08@ATCLU01,p2-hv07@P2-Cluster01"))
    o.append(check("Windows VMs per host", "SELECT CONCAT(host_id, ':', vms) AS v FROM (" + bind(vw["HOST_WINDOWS_VMS"], [D]) + ") q", "11:1,12:1"))
    o.append(check("host position", "SELECT CONCAT(unit_id, ':', product_key, ':', CAST(quantity AS DOUBLE)) AS v FROM (" + bind(vw["HOST_POSITION"], [D]) + ") q", "12:win.dc.core:16"))
    print("\n".join(o))


if __name__ == "__main__":
    main()
