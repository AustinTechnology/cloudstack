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
"""Recovery Labs sandbox lane SQL audit (the lane's counterpart of sql_audit.py, which is core's and only reads JdbcRlStore).

Prints a script for a disposable MariaDB 10.11 (see db_check_sandbox.sh) that:
  1. applies every schema file twice (idempotence),
  2. creates stand-ins for the four CloudStack tables JdbcNetworkFacts reads, with the real column names and types of
     schema-2214to30.sql, NetworkVO and VlanVO (the real tables need the whole CloudStack schema),
  3. EXPLAINs every statement constant of JdbcSandboxStore and JdbcNetworkFacts (every `Q_*` constant),
  4. runs the lease, release and quarantine statements as a scenario, so the exclusive lease is proved on MariaDB and not only in a memory copy.
"""
import os
import re

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
java = root + '/java/org/apache/cloudstack/recoverylabs/sandbox/'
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
        s += (str(v) if isinstance(v, int) else "'" + v + "'") + rest
    return s


out = ['CREATE DATABASE IF NOT EXISTS cloud;']
stmts = []
for f in sorted(os.listdir(schema_dir)):
    lines = [l for l in open(schema_dir + f).read().split('\n') if not l.strip().startswith('--')]
    for s in '\n'.join(lines).split(';'):
        if s.strip():
            stmts.append(s.strip() + ';')
out += stmts + stmts

# stand-ins: real column names and types, no foreign keys
out += [
    "CREATE TABLE IF NOT EXISTS cloud.physical_network (id bigint unsigned NOT NULL AUTO_INCREMENT, name varchar(255) NOT NULL, vnet varchar(255), removed datetime, PRIMARY KEY (id), INDEX i_physical_network__removed(removed)) ENGINE=InnoDB;",
    "CREATE TABLE IF NOT EXISTS cloud.physical_network_traffic_types (id bigint unsigned NOT NULL AUTO_INCREMENT, physical_network_id bigint unsigned NOT NULL, traffic_type varchar(32) NOT NULL, vlan varchar(255), PRIMARY KEY (id), UNIQUE KEY (physical_network_id, traffic_type)) ENGINE=InnoDB;",
    "CREATE TABLE IF NOT EXISTS cloud.networks (id bigint unsigned NOT NULL AUTO_INCREMENT, name varchar(255), broadcast_uri varchar(255), removed datetime, PRIMARY KEY (id), INDEX i_networks__removed(removed)) ENGINE=InnoDB;",
    "CREATE TABLE IF NOT EXISTS cloud.vlan (id bigint unsigned NOT NULL AUTO_INCREMENT, vlan_id varchar(255), vlan_type varchar(255), removed datetime, PRIMARY KEY (id)) ENGINE=InnoDB;",
]

consts = {}
consts.update(constants(java + 'JdbcSandboxStore.java'))
facts = constants(java + 'JdbcNetworkFacts.java')
consts.update(facts)
audited = []
for name, sql in consts.items():
    if name.startswith('Q_'):
        audited.append(name)
        out.append("SELECT '== EXPLAIN %s';" % name)
        out.append('EXPLAIN ' + sql.replace('?', '1') + ';')

# scenario: the statements as the store sends them, in the order of a real run
S = consts
out.append("SELECT '== scenario';")
out.append("INSERT INTO cloud.rl_run (uuid, job_id, domain_id, queued) VALUES ('run-uuid-1', 1, 2, NOW()), ('run-uuid-2', 1, 2, NOW());")
out.append("INSERT INTO cloud.rl_job (uuid, name, domain_id, source_id, lab_id, created) VALUES ('job-uuid-1', 'nightly', 2, 1, 1, NOW());")
for v in (1100, 1101, 1102):
    out.append(fill(S['Q_VLAN_ADD'], 'u%d' % v, v, 'free', '2026-12-02 00:00:00'))
out.append("SELECT 'lease run 1 (expect 1100): rows updated next' AS step;")
out.append(fill(S['Q_VLAN_LEASE'], 1, '2026-12-02 00:01:00') + ';')
out.append(fill(S['Q_VLAN_HELD'], 1) + ';')
out.append("SELECT 'lease run 2 (expect 1101)' AS step;")
out.append(fill(S['Q_VLAN_LEASE'], 2, '2026-12-02 00:02:00') + ';')
out.append(fill(S['Q_VLAN_HELD'], 2) + ';')
out.append("SELECT 'run 1 holds 1100 (expect 1 row), 1101 (expect 0 rows)' AS step;")
out.append(fill(S['Q_VLAN_HOLDS'], 1, 1100) + ';')
out.append(fill(S['Q_VLAN_HOLDS'], 1, 1101) + ';')
out.append("SELECT 'remove leased 1100 (expect 0 rows deleted), free 1102 (expect 1)' AS step;")
out.append(fill(S['Q_VLAN_REMOVE'], 1100) + '; SELECT ROW_COUNT() AS deleted;')
out.append(fill(S['Q_VLAN_REMOVE'], 1102) + '; SELECT ROW_COUNT() AS deleted;')
out.append("SELECT 'pool exhausted: lease run 3 updates 0 rows' AS step;")
out.append(fill(S['Q_VLAN_LEASE'], 3, '2026-12-02 00:03:00') + '; SELECT ROW_COUNT() AS leased;')
out.append("SELECT 'quarantine run 1' AS step;")
out.append(fill(S['Q_VLAN_QUARANTINE_RUN'], '2026-12-02 00:04:00', 'teardown incomplete', 1) + ';')
out.append(fill(S['Q_VLAN_ALL']) + ';' if '?' not in S['Q_VLAN_ALL'] else '')
out.append("SELECT 'quarantined 1100 is not leasable: lease run 3 updates 0 rows' AS step;")
out.append(fill(S['Q_VLAN_LEASE'], 3, '2026-12-02 00:05:00') + '; SELECT ROW_COUNT() AS leased;')
out.append("SELECT 'admin release of run 1 (vlan 0 and 1100) frees 1100' AS step;")
out.append(fill(S['Q_VLAN_RELEASE_RUN'], 1) + ';')
out.append(fill(S['Q_VLAN_ONE'], 1100) + ';')
out.append("SELECT 'quarantine a free vlan of a lost lease (run 9, 1100)' AS step;")
out.append(fill(S['Q_VLAN_QUARANTINE_RUN'], '2026-12-02 00:06:00', 'lost', 9) + '; SELECT ROW_COUNT() AS by_run;')
out.append(fill(S['Q_VLAN_QUARANTINE_FREE'], 9, '2026-12-02 00:06:00', 'lost', 1100) + '; SELECT ROW_COUNT() AS by_vlan;')
out.append(fill(S['Q_VLAN_ONE'], 1100) + ';')
out.append("SELECT 'stale lease: run 2 is DONE but still holds 1101, run 1 quarantined 1100 stays (expect 1 freed)' AS step;")
out.append(fill(S['Q_VLAN_LEASE'], 2, '2026-12-02 00:07:00') + ';')
out.append("UPDATE cloud.rl_run SET phase = 'DONE' WHERE id IN (1, 2);")
out.append(S['Q_VLAN_STALE'] + '; SELECT ROW_COUNT() AS freed;')
out.append(fill(S['Q_VLAN_ALL']) + ';')
out.append("SELECT 'duplicate VLAN is refused by the unique key (expect an error next)' AS step;")
out.append(fill(S['Q_VLAN_ADD'], 'dup', 1100, 'free', '2026-12-02 00:00:00'))
out.append("SELECT 'scripts: v1, v2, delete, v3' AS step;")
for ver in (1, 2):
    out.append(fill(S['Q_SCRIPT_ADD'], 'su%d' % ver, 'smb', ver, 'd', 'sh', 300, 'echo v%d' % ver, 'admin', '2026-12-02 00:00:00'))
out.append(fill(S['Q_SCRIPT_LATEST'], 'smb') + ';')
out.append(fill(S['Q_SCRIPT_VERSION'], 'smb', 1) + ';')
out.append(fill(S['Q_SCRIPT_REMOVE'], '2026-12-02 01:00:00', 'smb') + ';')
out.append(fill(S['Q_SCRIPT_LATEST'], 'smb') + '; SELECT FOUND_ROWS() AS live_after_delete;')
out.append(fill(S['Q_SCRIPT_MAX'], 'smb') + ';')
out.append(fill(S['Q_SCRIPT_ADD'], 'su3', 'smb', 3, 'd', 'sh', 300, 'echo v3', 'admin', '2026-12-02 02:00:00'))
out.append("SELECT 'a 64 KiB body fits' AS step;")
out.append(fill(S['Q_SCRIPT_ADD'], 'su4', 'big', 1, 'd', 'sh', 300, 'x' * 65536, 'admin', '2026-12-02 02:00:00'))
out.append("SELECT LENGTH(body) AS big_len FROM cloud.rl_script WHERE name = 'big';")
out.append("SELECT '== audited %d statements: %s';" % (len(audited), ' '.join(sorted(audited))))

print('\n'.join((l if l.rstrip().endswith(';') else l + ';') for l in out if l))
