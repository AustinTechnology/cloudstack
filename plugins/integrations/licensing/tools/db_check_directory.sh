#!/bin/bash
# Directory lane DB check on dg-docker01 (container lic-dir-mdb): the real CloudStack table structures, the five schema files applied twice,
# the lane's smoke (directory_smoke.py: every line must say PASS) and the EXPLAIN audit of every statement (sql_audit.py, which scans the whole plugin).
# Usage: db_check_directory.sh <licensing module dir> <cs-structure.sql>
set -eu
MOD=${1:-$HOME/src/licensing/directory/plugins/integrations/licensing}
CS=${2:-$HOME/.hermes/cache/scratch/lic/cs-structure.sql}
OUT=$HOME/.hermes/cache/scratch/licdir/db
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
ssh $H 'docker rm -f lic-dir-mdb >/dev/null 2>&1; docker run -d --name lic-dir-mdb -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 mariadb:10.11 >/dev/null'
for i in $(seq 1 30); do ssh $H docker exec lic-dir-mdb mariadb -e 'select 1' >/dev/null 2>&1 && break; sleep 2; done
sleep 3
M="ssh $H docker exec -i lic-dir-mdb mariadb"
echo 'create database cloud' | $M
(echo 'SET foreign_key_checks=0; USE cloud;'; cat "$CS") | $M
echo "== schema pass 1 and pass 2 (second must change nothing)"
$M < $OUT/schema_pass.sql
$M < $OUT/schema_pass.sql
echo "select table_name from information_schema.tables where table_schema='cloud' and table_name like 'spla\\_%' order by 1" | $M
echo "== directory smoke"
python3 $MOD/tools/directory_smoke.py $MOD/src/main/java > $OUT/smoke.sql
$M -t < $OUT/smoke.sql | tee $OUT/smoke.out
echo "FAIL lines: $(grep -c FAIL $OUT/smoke.out || true)   PASS lines: $(grep -c PASS $OUT/smoke.out || true)"
echo "== EXPLAIN audit (every statement; a failure is a wrong table or column name)"
python3 $MOD/tools/sql_audit.py $MOD/src/main/java > $OUT/explain.sql
echo "statements: $(grep -c EXPLAIN $OUT/explain.sql)"
(echo 'USE cloud;'; cat $OUT/explain.sql $MOD/tools/audit_extra.sql) | $M -t > $OUT/explain.out
echo "ERROR lines: $(grep -c ERROR $OUT/explain.out || true)"
echo "== full table scans (type ALL) in the lane's statements"
grep -B3 -E "\| ALL " $OUT/explain.out | grep -i "directory\|user_count" || echo none
ssh $H 'docker rm -f lic-dir-mdb >/dev/null'
