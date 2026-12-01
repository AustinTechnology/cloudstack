#!/usr/bin/env python3
"""CDR lane DB check (DESIGN 16.4): applies every voice schema file twice, runs the lane's SQL smoke (cdr_smoke_gen.py writes it), prints PASS or
FAIL per check and the EXPLAIN of every hot statement over ~30k filler rows.

    docker run -d --name voice-cdr-mdb -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 -e MARIADB_DATABASE=cloud mariadb:10.11     # on the lab docker host
    python3 cdr_db_check.py [ssh-host]                                                                                    # default dg-docker01-hermes
    docker rm -f voice-cdr-mdb

The lane's own tables are dropped and recreated first. Stand-ins are created for the CloudStack tables (domain, domain_details, configuration) and, when
the numbers or rating lane's schema has not landed, for voice_trunk, voice_did and voice_offering. Everything is written under ~/.hermes/cache/scratch/voice-cdr-db/."""
import os, re, subprocess, sys

HOME = os.path.expanduser("~")
OUT = HOME + "/.hermes/cache/scratch/voice-cdr-db"
os.makedirs(OUT, exist_ok=True)
SCHEMA = "src/main/resources/org/apache/cloudstack/voice/schema/voice-%s.sql"
HOST = sys.argv[1] if len(sys.argv) > 1 else "dg-docker01-hermes"
MOD = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = {a: MOD for a in ["core", "numbers", "ordering", "rating", "cdr", "pbx", "phones"]}


def statements(sql):
    clean = "\n".join(l for l in sql.split("\n") if not l.strip().startswith("--"))
    return [s for s in clean.split(";") if s.strip()]


def mdb(sql_text, force=False):
    cmd = ["ssh", HOST, "docker exec -i voice-cdr-mdb mariadb --table" + (" --force" if force else "")]
    r = subprocess.run(cmd, input=sql_text, capture_output=True, text=True)
    return r.stdout, r.stderr


schema = ""
for area in ["core", "numbers", "ordering", "rating", "cdr", "pbx", "phones"]:
    for s in statements(open(SRC[area] + "/" + SCHEMA % area).read()):
        schema += s.strip() + ";\n"
open(OUT + "/schema_pass.sql", "w").write(schema)

standins = """
CREATE TABLE IF NOT EXISTS cloud.domain (id bigint unsigned PRIMARY KEY, uuid varchar(40), name varchar(255), parent bigint unsigned NULL, path varchar(255), removed datetime NULL, KEY (path));
CREATE TABLE IF NOT EXISTS cloud.domain_details (id bigint auto_increment PRIMARY KEY, domain_id bigint unsigned, name varchar(255), value varchar(1024), KEY (domain_id, name));
CREATE TABLE IF NOT EXISTS cloud.configuration (name varchar(255) PRIMARY KEY, value varchar(4095));
"""
mdb("DROP TABLE IF EXISTS cloud.voice_cdr, cloud.voice_bill_snapshot, cloud.voice_cdr_reconcile, cloud.voice_usage_daily, cloud.voice_cdr_coverage, cloud.voice_cdr_alert;")
print("== schema pass 1")
o, e = mdb(standins + schema)
print(e.strip()[-400:] or "ok")
print("== stand-ins for lane tables that have not landed")
mdb("""
CREATE TABLE IF NOT EXISTS cloud.voice_trunk (id bigint unsigned AUTO_INCREMENT PRIMARY KEY, uuid varchar(40), provider_id bigint unsigned, type varchar(16) DEFAULT 'sip', carrier_id varchar(64), sip_user varchar(32), alias varchar(128), cid_number varchar(32), created datetime, removed datetime NULL, UNIQUE KEY (uuid));
CREATE TABLE IF NOT EXISTS cloud.voice_did (id bigint unsigned AUTO_INCREMENT PRIMARY KEY, uuid varchar(40), provider_id bigint unsigned, number varchar(20), range_size int DEFAULT 1, kind varchar(16) DEFAULT 'geographic', created datetime, removed datetime NULL, UNIQUE KEY (provider_id, number), KEY (number));
CREATE TABLE IF NOT EXISTS cloud.voice_offering (id bigint unsigned AUTO_INCREMENT PRIMARY KEY, uuid varchar(40), name varchar(128), plan_type varchar(16) DEFAULT 'payg', allowance_minutes int NULL, removed datetime NULL);
INSERT INTO cloud.voice_offering (uuid, name) SELECT UUID(), 'PAYG' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM cloud.voice_offering);
""")
print("== schema pass 2 (must change nothing)")
o, e = mdb(schema)
print(e.strip()[-400:] or "ok")
o, e = mdb("select table_name from information_schema.tables where table_schema='cloud' and table_name like 'voice\\_cdr%' or table_name in ('voice_bill_snapshot','voice_usage_daily') order by 1")
print(o)

smoke = subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "cdr_smoke_gen.py")], capture_output=True, text=True, check=True).stdout
print("== smoke")
o, e = mdb(smoke)
open(OUT + "/smoke.out", "w").write(o)
print(o[-6000:])
print("stderr:", e.strip()[-1500:] or "none")
