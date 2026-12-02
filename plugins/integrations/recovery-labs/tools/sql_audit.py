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
"""Recovery Labs SQL audit: prints a script that applies every schema file twice (idempotence) and EXPLAINs every statement JdbcRlStore sends.

Statements a lane adds in its own store classes are not found here: extend `calls` or run the lane's own list through the same script. Pipe the
output to a disposable MariaDB 10.11 (see db_check.sh). The statements built dynamically (listRuns' WHERE builder) are listed by hand below.
"""
import re, sys, os

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
src = open(root + '/java/org/apache/cloudstack/recoverylabs/core/JdbcRlStore.java').read()
out = ['CREATE DATABASE IF NOT EXISTS cloud;']
schema = open(root + '/resources/org/apache/cloudstack/recoverylabs/schema/10-core.sql').read()
stmts = []
for f in sorted(os.listdir(root + '/resources/org/apache/cloudstack/recoverylabs/schema')):
    text = open(root + '/resources/org/apache/cloudstack/recoverylabs/schema/' + f).read()
    lines = [l for l in text.split('\n') if not l.strip().startswith('--')]
    for s in '\n'.join(lines).split(';'):
        if s.strip():
            stmts.append(s.strip() + ';')
# apply twice: idempotence
out += stmts + stmts

# extract SQL from RlDb calls
calls = []
for m in re.finditer(r'RlDb\.(?:query|queryOne|update|insert)\(', src):
    i = m.end()
    parts = []
    while True:
        while src[i] in ' \n\t':
            i += 1
        if src[i] != '"':
            # a variable such as sql.toString(): skip dynamic ones
            break
        j = i + 1
        buf = ''
        while src[j] != '"':
            if src[j] == '\\':
                buf += src[j + 1]
                j += 2
                continue
            buf += src[j]
            j += 1
        parts.append(buf)
        i = j + 1
        while src[i] in ' \n\t':
            i += 1
        if src[i] == '+':
            i += 1
            continue
        break
    if parts:
        calls.append(''.join(parts))
# the listRuns builder: add its variants by hand
calls += ['SELECT * FROM cloud.rl_run WHERE 1=1 AND job_id = ? AND domain_id = ? ORDER BY id DESC LIMIT 50']
calls += ['SELECT * FROM cloud.rl_history WHERE resource_type = ? AND resource_uuid = ? ORDER BY id DESC LIMIT 500']
seen = set()
n = 0
for c in calls:
    if c in seen:
        continue
    seen.add(c)
    sql = c.replace('?', '1')
    out.append('EXPLAIN ' + sql + ';')
    n += 1
sys.stderr.write('statements explained: %d\n' % n)
print('\n'.join(out))
