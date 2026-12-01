#!/bin/bash
# Numbers lane: applies voice-core.sql + voice-numbers.sql twice to a disposable MariaDB 10.11 on dg-docker01 (container voice-numbers-mdb, database `cloud`,
# no published port, tmpfs), runs sql_smoke_numbers.sql and EXPLAINs every statement the numbers package sends through VoiceDb. Removes the container at the end.
set -eu
MOD=$HOME/src/voice/numbers/plugins/integrations/voice
OUT=$HOME/.hermes/cache/scratch/voice-numbers-db
mkdir -p $OUT
python3 - "$MOD" "$OUT" <<'PY'
import sys
mod, out = sys.argv[1], sys.argv[2]
def statements(sql):
    clean = "\n".join(l for l in sql.split("\n") if not l.strip().startswith("--"))
    return [s for s in clean.split(";") if s.strip()]
with open(out + "/schema_pass.sql", "w") as f:
    for area in ["core", "numbers"]:
        p = "%s/src/main/resources/org/apache/cloudstack/voice/schema/voice-%s.sql" % (mod, area)
        for s in statements(open(p).read()):
            f.write(s.strip() + ";\n")
PY
H=dg-docker01-hermes
ssh $H docker rm -f voice-numbers-mdb >/dev/null 2>&1 || true
ssh $H docker run -d --name voice-numbers-mdb --tmpfs /var/lib/mysql -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 -e MARIADB_DATABASE=cloud mariadb:10.11 >/dev/null
for i in $(seq 1 40); do ssh $H docker exec voice-numbers-mdb mariadb -e 'select 1' >/dev/null 2>&1 && break; sleep 2; done
M="ssh $H docker exec -i voice-numbers-mdb mariadb"
echo "== schema pass 1 and pass 2 (the second must change nothing and print no error)"
$M < $OUT/schema_pass.sql 2>&1 | tail -3
$M < $OUT/schema_pass.sql 2>&1 | tail -3
echo "select table_name from information_schema.tables where table_schema='cloud' and table_name like 'voice\\_%' order by 1" | $M
echo "== smoke"
$M < $MOD/tools/sql_smoke_numbers.sql 2>&1
echo "== load a realistic volume, then the EXPLAIN audit (every statement the numbers package sends)"
$M < $MOD/tools/sql_load_numbers.sql 2>&1 | tail -3
python3 $MOD/tools/sql_audit.py $MOD/src/main/java/org/apache/cloudstack/voice/numbers 2>/dev/null > $OUT/explain.sql
python3 - $OUT <<'PY'
import sys
out = sys.argv[1]
n = 0
with open(out + "/explain_marked.sql", "w") as f:
    for l in open(out + "/explain.sql").read().split("\n"):
        if l.startswith("EXPLAIN"):
            n += 1
            f.write("SELECT 'S%d' AS stmt;\n" % n)
        f.write(l + "\n")
PY
echo "statements: $(grep -c '^EXPLAIN' $OUT/explain.sql)"
$M --force < $OUT/explain_marked.sql > $OUT/explain.out 2> $OUT/explain.err || true
echo "errors:"; head -30 $OUT/explain.err
python3 - $OUT <<'PY'
import sys
out = sys.argv[1]
sql = [l for l in open(out + "/explain.sql").read().split("\n") if l.startswith("EXPLAIN")]
cur, hdr, seen = None, None, 0
for l in open(out + "/explain.out").read().split("\n"):
    p = l.split("\t")
    if len(p) == 1 and p[0].startswith("S") and p[0][1:].isdigit():
        cur = int(p[0][1:])
    elif p[0] == "id" and "select_type" in p:
        hdr = p
    elif hdr and len(p) == len(hdr) and p[0].isdigit():
        seen += 1
        r = dict(zip(hdr, p))
        if r["type"] == "ALL":
            print("FULL SCAN %s rows=%s: %s" % (r["table"], r["rows"], sql[cur - 1][:150]))
print("plan rows: %d" % seen)
PY
ssh $H docker rm -f voice-numbers-mdb >/dev/null
echo "container removed"
