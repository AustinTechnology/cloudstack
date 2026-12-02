#!/usr/bin/env python3
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
"""Database checks for the UniFi OS plugin (DESIGN 1.3, 10.4 item 11). They need a MariaDB 10.11 with the CloudStack tables the plugin reads
(structure only is enough) and never touch a production or lab CloudStack database.

  UOS_MYSQL='docker --context hermes-remote exec -i uos-schema-test mariadb -uroot -puostest cloud'
  db-checks.py schema   <schema.sql>        apply the file twice, in the installer's statement-by-statement way, and compare the result
  db-checks.py seed                         fill the plugin tables and the CloudStack tables they join with synthetic rows, ANALYZE them
  db-checks.py explain  <statements.sql>    EXPLAIN every statement (target/uos-statements.sql, written by SchemaAndSqlTest; the billing lane's is
                                            target/uos-billing-statements.sql, written by BillingSchemaTest)
The billing statements also read halo_customer_mapping (HaloPSA module, halopsa-core.sql); create it in the throwaway database before 'seed'.
"""
import os
import re
import shlex
import subprocess
import sys

MYSQL = shlex.split(os.environ.get('UOS_MYSQL', ''))
if not MYSQL:
    sys.exit('set UOS_MYSQL to the mariadb client command, ending in the database name')


def run(sql, table=False):
    cmd = MYSQL + (['--table'] if table else ['--batch', '--raw'])
    p = subprocess.run(cmd, input=sql, text=True, capture_output=True)
    if p.returncode != 0:
        raise RuntimeError(p.stderr.strip())
    return p.stdout


def statements(text):
    """The installer's splitter: whole-line comments dropped, split on a semicolon."""
    keep = [l for l in text.split('\n') if not l.strip().startswith('--')]
    return [s for s in '\n'.join(keep).split(';') if s.strip()]


def schema(path):
    text = open(path).read()
    stmts = statements(text)
    for n in (1, 2):
        for s in stmts:
            run(s)
        print('pass %d: %d statements applied' % (n, len(stmts)))
        snap = run("SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT FROM information_schema.COLUMNS "
                   "WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME LIKE 'uos\\_%' ORDER BY TABLE_NAME, ORDINAL_POSITION")
        idx = run("SELECT TABLE_NAME, INDEX_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) FROM information_schema.STATISTICS "
                  "WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME LIKE 'uos\\_%' GROUP BY TABLE_NAME, INDEX_NAME ORDER BY 1, 2")
        seeds = run("SELECT name, meter_key, ram_limit_mb, ram_request_mb, cpu_limit_milli, cpu_request_milli, volume_gb, price_monthly_ex FROM uos_offering ORDER BY sort_key")
        if n == 1:
            first = (snap, idx, seeds)
        elif (snap, idx, seeds) != first:
            sys.exit('FAIL: the second application changed the schema or the seed rows')
    tables = sorted(set(l.split('\t')[0] for l in snap.strip().split('\n')[1:]))
    print('tables:', ', '.join(tables))
    print('indexes:\n' + idx)
    print('seed offerings after two passes:\n' + seeds)
    print('OK: applied twice on %s, identical result, seed rows not duplicated' % run('SELECT VERSION()').split('\n')[1])


def seed():
    # About 3000 rows in each plugin table, and a domain tree, so the optimiser has statistics to choose by.
    sql = """
INSERT INTO uos_cluster (uuid, name, kubernetes_cluster_id, api_url, ca_pem, network_id, ingress_ip_id, stun_port_start, stun_port_end, created)
  SELECT CONCAT('c', seq), CONCAT('cluster', seq), seq, 'https://x', 'pem', 1, 1, 3480, 3499, NOW() FROM seq_1_to_20;
INSERT INTO uos_controller (uuid, name, active_name, domain_id, account_id, cluster_id, offering_id, namespace, uos_uuid, version_requested, state, stun_port, created, node_name)
  SELECT CONCAT('u', seq), CONCAT('name', seq), IF(seq % 10 = 0, NULL, CONCAT('name', seq)), 1 + seq % 200, 1 + seq % 400, 1 + seq % 3, 1 + seq % 3, CONCAT('uos-', seq), CONCAT('v', seq), '5.1.42',
    ELT(1 + seq % 4, 'creating', 'active', 'retained', 'purged'), 3000 + seq, NOW(), CONCAT('node', seq % 5) FROM seq_1_to_3000;
INSERT INTO uos_stun_port (cluster_id, port, controller_id, state, updated) SELECT 1 + seq % 3, seq, IF(seq % 2 = 0, seq, NULL), ELT(1 + seq % 3, 'free', 'allocated', 'held'), NOW() FROM seq_1_to_3000;
INSERT INTO uos_controller_event (controller_id, created, type, description) SELECT 1 + seq % 3000, NOW(), 'STATUS_CHANGED', 'x' FROM seq_1_to_30000;
INSERT INTO uos_controller_retention (controller_id, deleted_at, purge_after, purged_at) SELECT seq, NOW(), NOW() + INTERVAL seq HOUR, IF(seq % 2 = 0, NOW(), NULL) FROM seq_1_to_3000;
INSERT INTO uos_backup_upload (uuid, domain_id, account_id, filename, kind, size_bytes, sha256, state, created, expires) SELECT CONCAT('b', seq), 1, 1, 'f.unf', 'unf', 10, 'x', ELT(1 + seq % 4, 'uploading', 'complete', 'consumed', 'expired'), NOW(), NOW() + INTERVAL seq HOUR FROM seq_1_to_3000;
INSERT INTO uos_backup_chunk (upload_id, idx, data) SELECT 1 + seq % 3000, seq, 'x' FROM seq_1_to_3000;
INSERT INTO uos_offering_domain (offering_id, domain_id) SELECT 1 + seq % 3, seq FROM seq_1_to_300;
INSERT INTO domain (id, name, uuid, path, level, owner, parent, created, removed, state)
  SELECT 1000 + seq, CONCAT('d', seq), CONCAT('d-', seq), CONCAT('/ROOT/d', seq, '/'), 1, 1, 1, NOW(), NULL, 'Active' FROM seq_1_to_200;
INSERT INTO uos_billing_snapshot (snapshot_key, period_key, period_from, period_to, rows_json, created) SELECT SHA2(seq, 256), CONCAT('halo:', 2020 + seq % 8), '2026-11-01', '2026-12-01', '[]', NOW() FROM seq_1_to_3000;
INSERT INTO halo_customer_mapping (uuid, halo_client_id, scope, domain_id, valid_from, created) SELECT CONCAT('m', seq), seq, 'domain', 1000 + seq % 200, '2025-01-01', NOW() FROM seq_1_to_1000;
ANALYZE TABLE uos_billing_snapshot, halo_customer_mapping, uos_cluster, uos_controller, uos_stun_port, uos_controller_event, uos_controller_retention, uos_backup_upload, uos_backup_chunk, uos_offering, uos_offering_domain, domain;
"""
    for s in statements(sql):
        run(s)
    print('synthetic rows loaded')


# Column name -> a literal of the right type, so the optimiser sees the comparison it will see at run time.
def literal(col):
    c = col.strip('`').lower()
    if c in ('uuid', 'name', 'active_name', 'path', 'protocol', 'value', 'key', 'node_name', 'filename', 'type', 'snapshot_key', 'period_key', 'applied_run_uuid', 'service_class'):
        return "'x'"
    if c in ('removed', 'created', 'expires', 'purge_after', 'deleted_at', 'updated', 'valid_from', 'valid_to', 'period_from', 'period_to', 'applied_at'):
        return "'2026-01-01 00:00:00'"
    return '1'


def concretise(sql):
    # INSERT ... VALUES (?, ?): NULL everywhere (the plan of a single-row insert does not depend on it)
    if sql.lstrip().upper().startswith('INSERT'):
        return sql.replace('?', 'NULL')
    # SET assignments: NULL; comparisons: typed by the column on the left
    head, sep, tail = sql.partition(' WHERE ')
    head = head.replace('?', 'NULL')
    tail = re.sub(r'([`\w.]+)\s*(=|<=|>=|<|>|LIKE)\s*\?', lambda m: '%s %s %s' % (m.group(1), m.group(2), literal(m.group(1).split('.')[-1])), tail)
    tail = re.sub(r'(LIMIT|OFFSET)\s*\?', r'\1 1', tail)
    tail = tail.replace('?', '1')
    return head + sep + tail


def explain(path):
    bad = []
    seen = 0
    for line in open(path).read().split(';\n'):
        sql = line.strip()
        if not sql:
            continue
        seen += 1
        # LIMIT/OFFSET in the SET-less part
        sql = re.sub(r'(LIMIT|OFFSET)\s*\?', r'\1 1', sql)
        q = 'EXPLAIN ' + concretise(sql)
        try:
            out = run(q)
        except RuntimeError as e:
            print('ERROR  %s\n       %s' % (sql[:150], e))
            bad.append(sql)
            continue
        rows = [r.split('\t') for r in out.strip().split('\n')[1:]]
        notes = []
        for r in rows:
            table, typ, key, nrows = r[2], r[3], r[5], r[8]
            full = typ == 'ALL'
            # an INSERT has no read plan; a table of a few rows is cheaper to scan than to seek
            if full and table not in ('NULL',) and not sql.upper().startswith('INSERT') and (nrows in ('NULL', '') or int(nrows) > 100):
                notes.append('FULL SCAN %s (rows %s)' % (table, nrows))
        verdict = 'WARN ' if notes else 'ok   '
        print('%s %s' % (verdict, ' | '.join('%s:%s:%s:%s' % (r[2], r[3], r[5], r[8]) for r in rows) if rows else '(no plan)'))
        print('       ' + sql[:170].replace('\n', ' '))
        if notes:
            bad.append(sql)
            for n in notes:
                print('       !! ' + n)
    print('\n%d statements explained, %d flagged' % (seen, len(bad)))
    return bad


if __name__ == '__main__':
    cmd = sys.argv[1] if len(sys.argv) > 1 else ''
    if cmd == 'schema':
        schema(sys.argv[2])
    elif cmd == 'seed':
        seed()
    elif cmd == 'explain':
        explain(sys.argv[2])
    else:
        sys.exit(__doc__)
