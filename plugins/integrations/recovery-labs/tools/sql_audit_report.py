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
"""Recovery Labs reports lane SQL audit (the lane's counterpart of sql_audit.py, which is core's and only reads JdbcRlStore).

Prints a script for a disposable MariaDB 10.11 (see db_check_report.sh) that:
  1. applies every schema file twice (idempotence),
  2. creates stand-ins for the three tables the lane only reads: halo_client_cache (HaloPSA, halopsa-core.sql), and rl_evidence and rl_worker
     (the evidence lane's 40-evidence.sql, uncommitted when this was written: the columns are the ones JdbcEvidenceIndex selects),
  3. EXPLAINs every statement constant of JdbcReportStore, JdbcEvidenceIndex and CloudNames (every `Q_*` constant),
  4. runs the report statements as a scenario: insert, the unique scheduled key, list filters, the Halo failure lookup, the Halo note update,
     retention, a 1 MiB body, and the evidence and name lookups.
"""
import os
import re

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
java = root + '/java/org/apache/cloudstack/recoverylabs/reports/'
schema_dir = root + '/resources/org/apache/cloudstack/recoverylabs/schema/'


def constants(path):
    """String constants of a Java file: NAME = "lit" + OTHER + "lit"; evaluated in order."""
    src = open(path).read()
    out = {}
    for m in re.finditer(r'static final String (\w+) = (.*?);\n', src, re.S):
        name, expr = m.group(1), m.group(2)
        value = ''
        ok = True
        for tok in re.finditer(r'"((?:[^"\\]|\\.)*)"|(\w+)', expr):
            if tok.group(1) is not None:
                value += tok.group(1).replace('\\"', '"')
            elif tok.group(2) in out:
                value += out[tok.group(2)]
            else:
                ok = False
        if ok:
            out[name] = value
    return out


def fill(sql, *vals):
    parts = sql.split('?')
    assert len(parts) == len(vals) + 1, (sql, vals)
    s = parts[0]
    for v, rest in zip(vals, parts[1:]):
        if v is None:
            lit = 'NULL'
        elif isinstance(v, int):
            lit = str(v)
        else:
            lit = "'" + v + "'"
        s += lit + rest
    return s


out = ['CREATE DATABASE IF NOT EXISTS cloud;']
stmts = []
for f in sorted(os.listdir(schema_dir)):
    lines = [l for l in open(schema_dir + f).read().split('\n') if not l.strip().startswith('--')]
    for s in '\n'.join(lines).split(';'):
        if s.strip():
            stmts.append(s.strip() + ';')
out += stmts + stmts

# stand-ins for what the lane only reads (no foreign keys)
out += [
    "CREATE TABLE IF NOT EXISTS cloud.halo_client_cache (halo_client_id bigint NOT NULL, name varchar(255) DEFAULT NULL, inactive tinyint NOT NULL DEFAULT 0, toplevel_id bigint DEFAULT NULL, refreshed datetime NOT NULL, PRIMARY KEY (halo_client_id)) ENGINE=InnoDB;",
    "CREATE TABLE IF NOT EXISTS cloud.rl_evidence (id bigint unsigned NOT NULL AUTO_INCREMENT, uuid varchar(40) NOT NULL, run_id bigint unsigned DEFAULT NULL, run_uuid varchar(40) DEFAULT NULL, domain_id bigint unsigned NOT NULL, vm_name varchar(128) DEFAULT NULL, kind varchar(16) NOT NULL, name varchar(255) NOT NULL, object_key varchar(600) NOT NULL, sha256 varchar(64) NOT NULL, size bigint NOT NULL DEFAULT 0, content_type varchar(100) DEFAULT NULL, method varchar(32) DEFAULT NULL, meta text DEFAULT NULL, captured datetime NOT NULL, created datetime NOT NULL, purged datetime DEFAULT NULL, PRIMARY KEY (id), UNIQUE KEY uk_rl_evidence_uuid (uuid)) ENGINE=InnoDB;",
    "CREATE TABLE IF NOT EXISTS cloud.rl_worker (id bigint unsigned NOT NULL AUTO_INCREMENT, uuid varchar(40) NOT NULL, name varchar(64) NOT NULL, pyz_sha256 varchar(64) DEFAULT NULL, running_pyz_sha256 varchar(64) DEFAULT NULL, PRIMARY KEY (id), UNIQUE KEY uk_rl_worker_uuid (uuid)) ENGINE=InnoDB;",
]

consts = {}
for f in ('JdbcReportStore.java', 'JdbcEvidenceIndex.java', 'CloudNames.java'):
    consts.update(constants(java + f))
audited = []
for name, sql in consts.items():
    if name.startswith('Q_'):
        audited.append(name)
        out.append("SELECT '== EXPLAIN %s';" % name)
        out.append('EXPLAIN ' + sql.replace('?', '1') + ';')

S = consts
cols = S['COLS']
out.append("SELECT '== scenario';")
ins = lambda uuid, kind, dom, job, run, period, result, sched, gen, state, dedupe: fill(
    S['Q_INSERT'], uuid, kind, dom, 42, job, run, 'run-uuid-%s' % run if run else None, period, 'name-' + uuid, 'run', result, 'summary',
    'reports/d/' + uuid, 'ev-' + uuid, 'stored in the evidence bucket', 'ab' * 32, 12, '<html>' + uuid + '</html>', sched, gen, 3, state, 'detail', 'text', dedupe, None, None)
out.append("SELECT 'insert a failed run report, a verified one, and a scheduled monthly' AS step;")
out.append(ins('r1', 'run', 7, 1, 1, '2026-12', 'Not verified', None, '2026-12-02 10:00:00', 'dry_run', 'recoverylabs:job-1:2026-12') + ';')
out.append(ins('r2', 'run', 7, 1, 2, '2026-12', 'Verified', None, '2026-12-03 10:00:00', 'none', None) + ';')
out.append(ins('m1', 'monthly', 7, None, None, '2026-11', None, 'monthly:7:2026-11', '2026-12-01 01:00:00', 'none', None) + ';')
out.append("SELECT 'a second scheduled monthly for the same customer and month (expect a duplicate-key error next)' AS step;")
out.append(ins('m2', 'monthly', 7, None, None, '2026-11', None, 'monthly:7:2026-11', '2026-12-01 01:00:01', 'none', None) + ';')
out.append("SELECT 'a manual monthly has no schedule key, so there can be several (expect ok)' AS step;")
out.append(ins('m3', 'monthly', 7, None, None, '2026-11', None, None, '2026-12-04 01:00:00', 'none', None) + ';')
out.append(ins('m4', 'monthly', 7, None, None, '2026-11', None, None, '2026-12-05 01:00:00', 'none', None) + ';')
out.append("SELECT 'scheduled exists (expect 1) / not (expect 0)' AS step;")
out.append(fill(S['Q_SCHEDULED'], 'monthly:7:2026-11') + ';')
out.append(fill(S['Q_SCHEDULED'], 'monthly:7:2026-10') + ';')
out.append("SELECT 'failure noted for job 1 under its dedupe key (expect 1), another job or key (expect 0)' AS step;")
out.append(fill(S['Q_FAILURE_NOTED'], 1, 'recoverylabs:job-1:2026-12') + ';')
out.append(fill(S['Q_FAILURE_NOTED'], 2, 'recoverylabs:job-1:2026-12') + ';')
out.append(fill(S['Q_FAILURE_NOTED'], 1, 'recoverylabs:job-1:2026-11') + ';')
out.append("SELECT 'list: all (expect 5, newest first), one domain, one run, monthly of a period' AS step;")
out.append(fill(S['Q_LIST'], None, None, None, None, None, None, None, None, 100).replace('SELECT ' + cols, 'SELECT id, uuid, kind, generated') + ';')
out.append(fill(S['Q_LIST'], 7, 7, None, None, None, None, None, None, 100).replace('SELECT ' + cols, 'SELECT id, uuid') + ';')
out.append(fill(S['Q_LIST'], None, None, 'run-uuid-1', 'run-uuid-1', None, None, None, None, 100).replace('SELECT ' + cols, 'SELECT id, uuid') + ';')
out.append(fill(S['Q_LIST'], None, None, None, None, 'monthly', 'monthly', '2026-11', '2026-11', 2).replace('SELECT ' + cols, 'SELECT id, uuid') + ';')
out.append("SELECT 'by id and uuid, body' AS step;")
out.append(fill(S['Q_BY_ID'], 1).replace('SELECT ' + cols, 'SELECT id, uuid, halo_note_state') + ';')
out.append(fill(S['Q_BY_UUID'], 'r2').replace('SELECT ' + cols, 'SELECT id, uuid, halo_note_state') + ';')
out.append(fill(S['Q_BODY'], 1) + ';')
out.append("SELECT 'save the Halo note of report 1 as sent to ticket 9001' AS step;")
out.append(fill(S['Q_SAVE_HALO'], 'sent', 'sent as a private note to Halo ticket 9001', 'text', 'recoverylabs:job-1:2026-12', 9001, '2026-12-02 10:05:00', 1) + ';')
out.append(fill(S['Q_BY_ID'], 1).replace('SELECT ' + cols, 'SELECT id, halo_note_state, halo_ticket_id, halo_sent') + ';')
out.append("SELECT 'retention: older than 2026-12-03 (expect m1, r1)' AS step;")
out.append(fill(S['Q_OLDER'], '2026-12-03 00:00:00', 200).replace('SELECT ' + cols, 'SELECT id, uuid, generated') + ';')
out.append(fill(S['Q_DELETE'], 1) + ';')
out.append("SELECT 'a 1 MiB body fits a mediumtext column' AS step;")
out.append(fill(S['Q_INSERT'], 'big', 'run', 7, 42, None, None, None, '2026-12', 'name-big', 'run', 'Verified', 'summary', None, None, 'kept', 'cd' * 32, 1048576,
                'x' * 1048576, None, '2026-12-06 10:00:00', 3, 'none', None, None, None, None, None) + ';')
out.append("SELECT LENGTH(body) AS big_len FROM cloud.rl_report WHERE uuid = 'big';")
out.append("SELECT 'evidence, worker and Halo name lookups on the stand-ins' AS step;")
out.append("INSERT INTO cloud.rl_evidence (uuid, domain_id, kind, name, object_key, sha256, size, method, meta, captured, created) VALUES ('ev-1', 7, 'file', 'f', 'runs/d/r/vm/f', '%s', 2048, 'offline mount', '{\"path\":\"C:\\\\x\"}', '2026-12-02 10:00:00', '2026-12-02 10:00:00');" % ('d2' * 32))
out.append("INSERT INTO cloud.rl_worker (uuid, name, pyz_sha256, running_pyz_sha256) VALUES ('w-1', 'rl-worker-p3', '%s', NULL);" % ('9f' * 32))
out.append("INSERT INTO cloud.halo_client_cache (halo_client_id, name, refreshed) VALUES (42, 'Acme Pty Ltd', NOW());")
out.append(fill(S['Q_EVIDENCE'], 'ev-1') + ';')
out.append(fill(S['Q_WORKER'], 'rl-worker-p3', 'rl-worker-p3') + ';')
out.append(fill(S['Q_HALO_NAME'], 42) + ';')
out.append(fill(S['Q_HALO_NAME'], 43) + ';')
out.append("SELECT '== audited %d statements: %s';" % (len(audited), ' '.join(sorted(audited))))

print('\n'.join((l if l.rstrip().endswith(';') else l + ';') for l in out if l))
