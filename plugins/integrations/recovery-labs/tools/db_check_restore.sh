#!/bin/bash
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
# Restore lane: applies the Recovery Labs schema twice and EXPLAINs every JdbcTargetStore statement (core's tools/db_check.sh does the same for JdbcRlStore) on a disposable MariaDB 10.11 container.
# The runners have no MariaDB or Docker: run it on a Docker host (dg-docker01 via `ssh dg-docker01-hermes`, image mariadb:10.11 is cached).
# Never pass SQL as an ssh argument (the remote shell re-splits the quoting): it goes through stdin.
# usage: tools/db_check_restore.sh [docker-ssh-host]     (default dg-docker01-hermes)
set -u
H=${1:-dg-docker01-hermes}
D=$(cd "$(dirname "$0")" && pwd)
ssh "$H" 'docker rm -f rlcheckrestore >/dev/null 2>&1; docker run -d --name rlcheckrestore -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 mariadb:10.11 >/dev/null'
ssh "$H" 'for i in $(seq 1 40); do docker exec rlcheckrestore mariadb -e "select 1" >/dev/null 2>&1 && break; sleep 2; done'
python3 "$D/sql_audit_restore.py" | ssh "$H" 'docker exec -i rlcheckrestore mariadb --force' 2>&1 | grep -iE "error|warn"
ssh "$H" 'docker exec rlcheckrestore mariadb -e "select table_name from information_schema.tables where table_schema=\"cloud\" order by 1"'
ssh "$H" 'docker rm -f rlcheckrestore >/dev/null'
