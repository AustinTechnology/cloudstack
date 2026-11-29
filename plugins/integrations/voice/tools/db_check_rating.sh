#!/bin/bash
# Rating lane DB check: applies every voice-*.sql twice to a disposable MariaDB 10.11 on dg-docker01 (container voice-rating-mdb, database `cloud`),
# runs the rating smoke, dumps the seed to the test resources (the Java tests read what the SQL really seeds), and EXPLAINs every statement the
# plugin sends. The container is removed at the end.
set -eu
MOD=${MOD:-$HOME/src/voice/rating/plugins/integrations/voice}
OUT=$HOME/.hermes/cache/scratch/voice-db-rating
mkdir -p $OUT
python3 - "$MOD" "$OUT" <<'PY'
import sys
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
H="ssh dg-docker01-hermes"
$H docker rm -f voice-rating-mdb >/dev/null 2>&1 || true
$H docker run -d --name voice-rating-mdb -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 -e MARIADB_DATABASE=cloud mariadb:10.11 >/dev/null
M="$H docker exec -i voice-rating-mdb mariadb"
for i in $(seq 1 60); do [ -n "$(echo "show databases like 'cloud'" | $M 2>/dev/null)" ] && break; sleep 2; done
echo "== schema pass 1 and pass 2"
$M < $OUT/schema_pass.sql 2>&1 | tail -3
$M < $OUT/schema_pass.sql 2>&1 | tail -3
echo "select table_name from information_schema.tables where table_schema='cloud' and table_name like 'voice\\_%' order by 1" | $M | tr '\n' ' '; echo
echo "== smoke"
$M -t < $MOD/tools/sql_smoke_rating.sql 2>&1
echo "== seed dump (compared with src/test/resources/rating)"
echo "SELECT priority, COALESCE(direction,'-'), COALESCE(rateplan_regex,'-'), COALESCE(destination_regex,'-'), COALESCE(source_regex,'-'), category FROM cloud.voice_category_rule ORDER BY priority" | $M -N -B > $OUT/seed-rules.tsv
echo "SELECT o.name, o.plan_type, o.plan_categories, r.category, r.mode, CAST(r.flagfall_ex AS DOUBLE), CAST(r.inbound_per_min_ex AS DOUBLE), CAST(r.outbound_per_min_ex AS DOUBLE), COALESCE(CAST(r.markup_multiplier AS DOUBLE),'-') FROM cloud.voice_offering o JOIN cloud.voice_offering_rate r ON r.offering_id = o.id ORDER BY o.name, r.category" | $M -N -B > $OUT/seed-offerings.tsv
echo "SELECT o.name, p.did_type, CAST(p.monthly_ex AS DOUBLE) FROM cloud.voice_offering o JOIN cloud.voice_offering_did_price p ON p.offering_id = o.id ORDER BY o.name, p.did_type" | $M -N -B > $OUT/seed-did-prices.tsv
R=$MOD/src/test/resources/rating
if [ "${UPDATE_SEED:-0}" = 1 ]; then cp $OUT/seed-rules.tsv $OUT/seed-offerings.tsv $OUT/seed-did-prices.tsv $R/; echo "seed files updated"; fi
for f in seed-rules.tsv seed-offerings.tsv seed-did-prices.tsv; do diff -q $OUT/$f $R/$f && echo "$f matches"; done
echo "== EXPLAIN audit (every statement the plugin sends)"
python3 $MOD/tools/sql_audit.py $MOD/src/main/java/org/apache/cloudstack/voice/rating 2>$OUT/audit.err > $OUT/explain.sql
grep -c '^EXPLAIN' $OUT/explain.sql
grep -c skipped $OUT/audit.err || true
$M --force < $OUT/explain.sql > $OUT/explain.out 2> $OUT/explain.err || true
echo "errors:"; head -30 $OUT/explain.err
echo "full scans (type=ALL) in the rating statements:"
python3 - $OUT <<'PY'
import sys,re
out=sys.argv[1]
sql=[l for l in open(out+"/explain.sql") if l.startswith("EXPLAIN")]
res=open(out+"/explain.out").read().split("\n")
print(len(res), "result lines")
PY
grep -c "ALL" $OUT/explain.out || true
if [ "${KEEP:-0}" != 1 ]; then $H docker rm -f voice-rating-mdb >/dev/null; echo "container removed"; fi
