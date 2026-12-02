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
# The scheduler lane's counterpart of db_check.sh: applies every schema file twice, EXPLAINs every JdbcScheduleStore statement and runs the claim and settle
# scenario on a disposable MariaDB 10.11 container (dg-docker01 via `ssh dg-docker01-hermes`). It prints the whole result (the scenario's answers are the point).
# It uses its own container name so it never removes another lane's rlcheck. SQL goes through stdin, never as an ssh argument.
# usage: tools/db_check_schedule.sh [docker-ssh-host]     (default dg-docker01-hermes)
set -u
H=${1:-dg-docker01-hermes}
D=$(cd "$(dirname "$0")" && pwd)
ssh "$H" 'docker rm -f rlcheck-schedule >/dev/null 2>&1; docker run -d --name rlcheck-schedule -e MARIADB_ALLOW_EMPTY_ROOT_PASSWORD=1 mariadb:10.11 >/dev/null'
ssh "$H" 'for i in $(seq 1 40); do docker exec rlcheck-schedule mariadb -e "select 1" >/dev/null 2>&1 && break; sleep 2; done'
python3 "$D/sql_audit_schedule.py" | ssh "$H" 'docker exec -i rlcheck-schedule mariadb --force --table' 2>&1
ssh "$H" 'docker exec rlcheck-schedule mariadb -e "show create table cloud.rl_schedule\\G"'
ssh "$H" 'docker rm -f rlcheck-schedule >/dev/null'
