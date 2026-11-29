#!/bin/bash
# Applies the voice schema files twice to a disposable MariaDB 10.11 on dg-docker01 (container voice-core-mdb, database `cloud`),
# splitting statements exactly as SchemaInstaller.statements() does, then runs the smoke and the EXPLAIN audit.
set -eu
MOD=$HOME/src/voice/core/plugins/integrations/voice
OUT=$HOME/.hermes/cache/scratch/voice-db
mkdir -p $OUT
python3 - "$MOD" "$OUT" <<'PY'
import sys, glob, os
mod, out = sys.argv[1], sys.argv[2]
def statements(sql):
    clean = "\n".join(l for l in sql.split("\n") if not l.strip().startswith("--"))
    return [s for s in clean.split(";") if s.strip()]
with open(out + "/schema_pass.sql", "w") as f:
    for area in ["core", "numbers", "ordering", "rating", "cdr", "pbx", "phones"]:
        p = "%s/src/main/resources/org/apache/cloudstack/voice/schema/voice-%s.sql" % (mod, area)
        for s in statements(open(p).read()):
            f.write(s.strip() + ";\n")
PY
M="ssh dg-docker01-hermes docker exec -i voice-core-mdb mariadb"
echo "== schema pass 1 and pass 2 (second must change nothing)"
$M < $OUT/schema_pass.sql 2>&1 | tail -3
$M < $OUT/schema_pass.sql 2>&1 | tail -3
echo "select table_name from information_schema.tables where table_schema='cloud' and table_name like 'voice\\_%' order by 1" | $M
echo "== smoke"
$M < $MOD/tools/sql_smoke_core.sql 2>&1
echo "== EXPLAIN audit (every statement the plugin sends)"
python3 $MOD/tools/sql_audit.py $MOD/src/main/java 2>/dev/null > $OUT/explain.sql
grep -c '^EXPLAIN' $OUT/explain.sql
$M --force < $OUT/explain.sql > $OUT/explain.out 2> $OUT/explain.err || true
echo "errors:"; cat $OUT/explain.err | head -30
echo "full scans (type=ALL) on voice tables:"; grep -c "ALL" $OUT/explain.out || true
