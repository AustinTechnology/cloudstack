#!/bin/bash
# Windows lane DB check on dg-docker01 (container lic-win-mdb, so it never collides with another lane's db_check.sh). The disposable MariaDB 10.11 holds the REAL
# CloudStack table structures: mysqldump --no-data of the lab for vm_instance, vm_instance_details, service_offering, guest_os, guest_os_category, host, cluster,
# domain, account, user. Applies the five schema files twice, runs windows_smoke.py (got must equal expect on every row), then EXPLAINs every statement that
# sql_audit.py can resolve from the plugin sources. Usage: db_check_windows.sh <licensing module dir> <cs-structure.sql>
set -eu
MOD=${1:-$HOME/src/licensing/windows/plugins/integrations/licensing}
CS=${2:-$HOME/.hermes/cache/scratch/licw/cs-structure.sql}
OUT=$HOME/.hermes/cache/scratch/licw/db
mkdir -p $OUT
python3 - "$MOD" "$OUT" <<'PY'
import sys
mod, out = sys.argv[1], sys.argv[2]
def statements(sql):
    clean = "\n".join(l for l in sql.split("\n") if not l.strip().startswith("--"))
    return [s for s in clean.split(";") if s.strip()]
with open(out + "/schema_pass.sql", "w") as f:
    for area in ["core", "windows", "directory", "report", "billing"]:
        for s in statements(open("%s/src/main/resources/org/apache/cloudstack/licensing/schema/spla-%s.sql" % (mod, area)).read()):
            f.write(s.strip() + ";\n")
PY
H=dg-docker01-hermes
ssh $H 'docker rm -f lic-win-mdb >/dev/null 2>&1; docker run -d --name lic-win-mdb -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 mariadb:10.11 >/dev/null'
for i in $(seq 1 30); do ssh $H docker exec lic-win-mdb mariadb -e 'select 1' >/dev/null 2>&1 && break; sleep 2; done
sleep 3
M="ssh $H docker exec -i lic-win-mdb mariadb"
echo 'create database cloud' | $M
(echo 'SET foreign_key_checks=0; USE cloud;'; cat "$CS") | $M
echo "== schema pass 1 and pass 2"
$M < $OUT/schema_pass.sql
$M < $OUT/schema_pass.sql
echo "select table_name from information_schema.tables where table_schema='cloud' and table_name in ('spla_vm_class','spla_host')" | $M
echo "== windows smoke (got must equal expect)"
python3 $MOD/tools/windows_smoke.py $MOD/src/main/java > $OUT/wsmoke.sql
$M -B < $OUT/wsmoke.sql > $OUT/wsmoke.out
python3 - $OUT/wsmoke.out <<'PY'
import sys
lines = [l.rstrip("\n").split("\t") for l in open(sys.argv[1]) if l.strip() and not l.startswith("test\t")]
bad = [l for l in lines if len(l) != 3 or l[1] != l[2]]
for l in lines:
    print(("FAIL " if l in bad else "ok   ") + " | ".join(l))
print("checks: %d, failed: %d" % (len(lines), len(bad)))
sys.exit(1 if bad else 0)
PY
echo "== EXPLAIN audit"
python3 $MOD/tools/sql_audit.py $MOD/src/main/java > $OUT/explain.sql
echo "statements: $(grep -c EXPLAIN $OUT/explain.sql)"
(echo 'USE cloud;'; cat $OUT/explain.sql) | $M -t > $OUT/explain.out
echo "errors: $(grep -c ERROR $OUT/explain.out || true)"
ssh $H 'docker rm -f lic-win-mdb >/dev/null'
