#!/usr/bin/env bash
# Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.
# Run from the module after packaging, as a non-root user inside a fresh network namespace.
set -euo pipefail
[[ $EUID != 0 && $(ip -o link show | cut -d: -f2 | xargs) = lo && -d target/test-classes ]]
t=$(mktemp -d "$PWD/target/db-probe.XXXXXX")
pid=
cleanup() { if [[ -n $pid ]]; then kill "$pid" 2>/dev/null || :; wait "$pid" || :; fi; rm -rf -- "$t"; }
trap cleanup EXIT
mariadb-install-db --no-defaults --auth-root-authentication-method=normal --skip-test-db --datadir="$t/data" >"$t/install.log" 2>&1
# The database is reachable only on loopback in the isolated namespace.
sock="/proc/$$/cwd/target/$(basename "$t")/m.sock"
mariadbd --no-defaults --datadir="$t/data" --socket="$sock" --pid-file="$t/m.pid" --bind-address=127.0.0.1 --port=3317 >"$t/server.log" 2>&1 & pid=$!
for n in {1..50}; do mariadb-admin --no-defaults --socket="$sock" ping --silent >/dev/null 2>&1 && break; sleep .2; done
mariadb --no-defaults --socket="$sock" -uroot -e 'CREATE DATABASE hvmig_synthetic'
cp=$(python3 -c 'import glob,xml.etree.ElementTree as E; r=E.parse(glob.glob("target/surefire-reports/TEST-*PlanCatalogTest.xml")[0]);print(r.find(".//property[@name=\"java.class.path\"]").get("value"))')
java -cp "$cp:${MYSQL_CONNECTOR_JAR:?Set MYSQL_CONNECTOR_JAR to the build host JDBC driver}" org.apache.cloudstack.hyperv.migration.PlanDatabaseProbe 3317
