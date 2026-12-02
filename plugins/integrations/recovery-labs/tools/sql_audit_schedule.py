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
"""Recovery Labs scheduler lane SQL audit (the lane's counterpart of sql_audit.py, which is core's and only reads JdbcRlStore).

Prints a script for a disposable MariaDB 10.11 (see db_check_schedule.sh) that:
  1. applies every schema file twice (idempotence),
  2. EXPLAINs every statement constant (`Q_*`) of JdbcScheduleStore,
  3. runs the statements as a scenario in the order of a real tick, so the compare-and-set that keeps two management servers from firing a schedule twice is
     proved on MariaDB and not only in the in-memory copy: a fire is claimed once, a second claim on the same next fire changes no row, a pending wait is settled
     once, an edit never touches the tick's columns, a paused or future schedule is not due.
"""
import os
import re

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
java = root + '/java/org/apache/cloudstack/recoverylabs/schedule/'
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
        s += ('NULL' if v is None else str(v) if isinstance(v, int) else "'" + v + "'") + rest
    return s


out = ['CREATE DATABASE IF NOT EXISTS cloud;']
stmts = []
for f in sorted(os.listdir(schema_dir)):
    lines = [l for l in open(schema_dir + f).read().split('\n') if not l.strip().startswith('--')]
    for s in '\n'.join(lines).split(';'):
        if s.strip():
            stmts.append(s.strip() + ';')
out += stmts + stmts

S = constants(java + 'JdbcScheduleStore.java')
audited = []
for name, sql in S.items():
    if name.startswith('Q_'):
        audited.append(name)
        out.append("SELECT '== EXPLAIN %s';" % name)
        out.append('EXPLAIN ' + sql.replace('?', '1') + ';')

T0 = '2026-12-02 18:00:00'
T1 = '2026-12-03 18:00:00'
out.append("SELECT '== scenario';")
out.append(fill(S['Q_INSERT'], 'sched-1', 7, '0 2 * * *', 120, 'Active', T0, 11, '2026-12-02 01:00:00'))
out.append(fill(S['Q_INSERT'], 'sched-2', 7, '0 3 * * 0', 60, 'Paused', None, 11, '2026-12-02 01:00:00'))
out.append(fill(S['Q_INSERT'], 'sched-3', 8, '0 4 1 * *', 120, 'Active', '2026-12-09 20:00:00', 11, '2026-12-02 01:00:00'))
out.append("SELECT 'due at 17:59 UTC (expect none), at 18:00 (expect sched-1 only: sched-2 is paused, sched-3 is next week)' AS step;")
out.append(fill(S['Q_DUE'], '2026-12-02 17:59:00') + ';')
out.append(fill(S['Q_DUE'], T0) + ';')
out.append("SELECT 'server A claims the fire (expect 1 row changed), server B claims the same fire (expect 0)' AS step;")
out.append(fill(S['Q_CLAIM'], T1, T0, 1, T0) + '; SELECT ROW_COUNT() AS claimed_by_a;')
out.append(fill(S['Q_CLAIM'], T1, T0, 1, T0) + '; SELECT ROW_COUNT() AS claimed_by_b;')
out.append(fill(S['Q_DUE'], T0) + '; SELECT FOUND_ROWS() AS due_after_claim;')
out.append("SELECT 'a paused schedule cannot be claimed (expect 0)' AS step;")
out.append(fill(S['Q_CLAIM'], T1, T0, 2, T0) + '; SELECT ROW_COUNT() AS claimed_paused;')
out.append("SELECT 'the run is queued: pending (expect sched-1)' AS step;")
out.append(fill(S['Q_SET_RUN'], 41, 1) + ';')
out.append(fill(S['Q_PENDING']) + ';')
out.append("SELECT 'an edit changes cron, window, state and next fire but not pending or last_run_id' AS step;")
out.append(fill(S['Q_EDIT'], '0 3 * * *', 90, 'Active', T1, 1) + ';')
out.append("SELECT cron, window_end_minutes, state, next_fire, last_fire, last_run_id, pending, no_capacity_skips FROM cloud.rl_schedule WHERE id = 1;")
out.append("SELECT 'settle with the wrong run (expect 0), with the right run (expect 1), again (expect 0)' AS step;")
out.append(fill(S['Q_SETTLE'], 1, 1, 99) + '; SELECT ROW_COUNT() AS wrong_run;')
out.append(fill(S['Q_SETTLE'], 1, 1, 41) + '; SELECT ROW_COUNT() AS first_settle;')
out.append(fill(S['Q_SETTLE'], 2, 1, 41) + '; SELECT ROW_COUNT() AS second_settle;')
out.append(fill(S['Q_ONE'], 1) + ';')
out.append("SELECT 'lookup by uuid and delete' AS step;")
out.append(fill(S['Q_BY_UUID'], 'sched-3') + ';')
out.append(fill(S['Q_DELETE'], 3) + '; SELECT ROW_COUNT() AS deleted;')
out.append(fill(S['Q_ALL']) + ';')
out.append("SELECT '== audited %d statements: %s';" % (len(audited), ' '.join(sorted(audited))))

print('\n'.join((l if l.rstrip().endswith(';') else l + ';') for l in out if l))
