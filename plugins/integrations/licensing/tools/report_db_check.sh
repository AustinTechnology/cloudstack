#!/bin/bash
# Report lane SQL check. Applies the Licensing schema files twice to a disposable MariaDB 10.11 on dg-docker01 (container lic-report-mdb, database `cloud`) that
# holds the REAL CloudStack table structures (cs-structure.sql, mysqldump --no-data of the lab), HaloPSA's halo_customer_mapping (from halopsa-core.sql) and a
# stand-in spla_bill_snapshot with the columns of DESIGN 9.2 (the billing lane's own file replaces it: CREATE ... IF NOT EXISTS). Then runs the report smoke
# (report_smoke.py: statements read from the Java constants) and the EXPLAIN audit of every statement the plugin sends (sql_audit.py).
# Usage: report_db_check.sh <licensing module dir> <cs-structure.sql> <halopsa-core.sql>
set -eu
MOD=${1:-$HOME/src/licensing/report/plugins/integrations/licensing}
CS=${2:-$HOME/.hermes/cache/scratch/lic/cs-structure.sql}
HALO=${3:-$MOD/../halopsa/src/main/resources/org/apache/cloudstack/halopsa/schema/halopsa-core.sql}
OUT=$HOME/.hermes/cache/scratch/lic/report-db
mkdir -p $OUT
python3 - "$MOD" "$OUT" "$HALO" <<'PY'
import sys
mod, out, halo = sys.argv[1], sys.argv[2], sys.argv[3]
def statements(sql):
    clean = "\n".join(l for l in sql.split("\n") if not l.strip().startswith("--"))
    return [s for s in clean.split(";") if s.strip()]
with open(out + "/schema_pass.sql", "w") as f:
    for area in ["core", "windows", "directory", "report", "billing"]:
        for s in statements(open("%s/src/main/resources/org/apache/cloudstack/licensing/schema/spla-%s.sql" % (mod, area)).read()):
            f.write(s.strip() + ";\n")
with open(out + "/halo_mapping.sql", "w") as f:
    for s in statements(open(halo).read()):
        if "`halo_customer_mapping`" in s and "CREATE TABLE" in s:
            f.write(s.strip() + ";\n")
with open(out + "/bill_standin.sql", "w") as f:
    f.write("CREATE TABLE IF NOT EXISTS `cloud`.`spla_bill_snapshot` (`id` bigint unsigned NOT NULL AUTO_INCREMENT, `snapshot_key` varchar(64) NOT NULL, `period_key` varchar(16) NOT NULL, "
            "`domain_id` bigint unsigned DEFAULT NULL, `meter_key` varchar(64) NOT NULL, `quantity` decimal(14,4) NOT NULL, `state` varchar(12) NOT NULL, `created` datetime NOT NULL, "
            "`run_uuid` varchar(40) DEFAULT NULL, PRIMARY KEY (`id`), KEY `idx_spla_bill_snapshot_period` (`period_key`, `state`), KEY `idx_spla_bill_snapshot_meter` (`meter_key`, `state`)) "
            "ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;\n")
PY
H=dg-docker01-hermes
ssh $H 'docker rm -f lic-report-mdb >/dev/null 2>&1; docker run -d --name lic-report-mdb -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 mariadb:10.11 >/dev/null'
for i in $(seq 1 30); do ssh $H docker exec lic-report-mdb mariadb -e 'select 1' >/dev/null 2>&1 && break; sleep 2; done
sleep 4
for i in $(seq 1 30); do ssh $H docker exec lic-report-mdb mariadb -e 'select 1' >/dev/null 2>&1 && break; sleep 2; done
M="ssh $H docker exec -i lic-report-mdb mariadb"
echo 'create database cloud' | $M
(echo 'SET foreign_key_checks=0; USE cloud;'; cat "$CS") | $M
(echo 'USE cloud;'; cat $OUT/halo_mapping.sql) | $M
echo "== schema pass 1 and pass 2 (second must change nothing)"
$M < $OUT/schema_pass.sql
$M < $OUT/schema_pass.sql
$M < $OUT/bill_standin.sql
echo "select table_name from information_schema.tables where table_schema='cloud' and table_name like 'spla\\_report%' order by 1" | $M
echo "== report smoke"
python3 $MOD/tools/report_smoke.py $MOD/src/main/java > $OUT/smoke.sql
$M -t < $OUT/smoke.sql > $OUT/smoke.out 2>&1 || true
echo "checks ok: $(grep -c '| ok' $OUT/smoke.out)   FAIL: $(grep -c 'FAIL' $OUT/smoke.out)   ERROR lines: $(grep -c 'ERROR' $OUT/smoke.out)"
grep -E "FAIL|ERROR" $OUT/smoke.out || true
echo "== EXPLAIN audit (every statement the plugin sends)"
python3 $MOD/tools/sql_audit.py $MOD/src/main/java > $OUT/explain.sql 2> $OUT/explain.skipped
echo "statements: $(grep -c EXPLAIN $OUT/explain.sql); skipped (built with a StringBuilder, audited by hand in audit_extra.sql): $(grep -c skipped $OUT/explain.skipped)"
(echo "SET sql_mode=''; USE cloud;"; cat $OUT/explain.sql $MOD/tools/audit_extra.sql) | $M -t > $OUT/explain.out 2>&1 || true
echo "ERROR lines: $(grep -c ERROR $OUT/explain.out)"
grep ERROR $OUT/explain.out || true
echo "== full table scans (type ALL) in the audit"
grep -E "\| ALL " $OUT/explain.out || echo none
ssh $H 'docker rm -f lic-report-mdb >/dev/null'
