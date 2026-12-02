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
"""Recovery Labs evidence lane SQL audit: prints a script that applies every schema file twice (idempotence) and EXPLAINs every statement the lane's
JdbcEvidenceRepo sends. Same method as sql_audit.py, which covers core's JdbcRlStore only; pipe the output to a disposable MariaDB 10.11 (see
db_check_evidence.sh).
"""
import os
import re
import sys

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
src = open(root + '/java/org/apache/cloudstack/recoverylabs/evidence/JdbcEvidenceRepo.java').read()
schema_dir = root + '/resources/org/apache/cloudstack/recoverylabs/schema'
out = ['CREATE DATABASE IF NOT EXISTS cloud;']
stmts = []
for f in sorted(os.listdir(schema_dir)):
    text = open(os.path.join(schema_dir, f)).read()
    lines = [l for l in text.split('\n') if not l.strip().startswith('--')]
    for s in '\n'.join(lines).split(';'):
        if s.strip():
            stmts.append(s.strip() + ';')
out += stmts + stmts  # applied twice: idempotence

calls = []
for m in re.finditer(r'RlDb\.(?:query|queryOne|update|insert)\(', src):
    i = m.end()
    parts = []
    while True:
        while src[i] in ' \n\t':
            i += 1
        if src[i] != '"':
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
seen = set()
n = 0
for c in calls:
    if c in seen:
        continue
    seen.add(c)
    out.append('EXPLAIN ' + c.replace('?', '1') + ';')
    n += 1
sys.stderr.write('statements explained: %d\n' % n)
print('\n'.join(out))
