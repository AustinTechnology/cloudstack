// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.
package org.apache.cloudstack.recoverylabs.sandbox;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;

/** Plain JDBC over core's {@link RlDb}, as the core store does. Every statement is listed by tools/sql_audit_sandbox.py and EXPLAINed. */
public class JdbcSandboxStore implements SandboxStore {
    // Every statement is a constant so that tools/sql_audit_sandbox.py can read, apply and EXPLAIN each one.
    private static final String VLAN_SELECT = "SELECT v.id, v.uuid, v.vlan, v.state, v.run_id, v.leased, v.quarantined, v.reason, v.created,"
            + " r.uuid AS run_uuid, r.domain_id AS domain_id, j.name AS job_name"
            + " FROM cloud.rl_vlan v LEFT JOIN cloud.rl_run r ON r.id = v.run_id LEFT JOIN cloud.rl_job j ON j.id = r.job_id";
    private static final String SCRIPT_COLS = "id, uuid, name, version, description, interpreter, timeout_sec, body, created_by, created, removed";
    private static final String Q_VLAN_BY_UUID = VLAN_SELECT + " WHERE v.uuid = ? ORDER BY v.vlan";
    private static final String Q_VLAN_BY_STATE = VLAN_SELECT + " WHERE v.state = ? ORDER BY v.vlan";
    private static final String Q_VLAN_ALL = VLAN_SELECT + " ORDER BY v.vlan";
    private static final String Q_VLAN_ONE = VLAN_SELECT + " WHERE v.vlan = ?";
    private static final String Q_VLAN_HELD = VLAN_SELECT + " WHERE v.run_id = ? AND v.state = 'leased'";
    private static final String Q_VLAN_ADD = "INSERT INTO cloud.rl_vlan (uuid, vlan, state, created) VALUES (?,?,?,?)";
    private static final String Q_VLAN_REMOVE = "DELETE FROM cloud.rl_vlan WHERE vlan = ? AND state = 'free'";
    private static final String Q_VLAN_LEASE = "UPDATE cloud.rl_vlan SET state = 'leased', run_id = ?, leased = ?, quarantined = NULL, reason = NULL"
            + " WHERE state = 'free' ORDER BY vlan LIMIT 1";
    private static final String Q_VLAN_STALE = "UPDATE cloud.rl_vlan v JOIN cloud.rl_run r ON r.id = v.run_id"
            + " SET v.state = 'free', v.run_id = NULL, v.leased = NULL WHERE v.state = 'leased' AND r.phase = 'DONE'";
    private static final String Q_VLAN_HOLDS = "SELECT id FROM cloud.rl_vlan WHERE run_id = ? AND vlan = ? AND state = 'leased'";
    private static final String Q_VLAN_RELEASE_ONE = "UPDATE cloud.rl_vlan SET state = 'free', run_id = NULL, leased = NULL, quarantined = NULL, reason = NULL"
            + " WHERE run_id = ? AND vlan = ? AND state IN ('leased','quarantined')";
    private static final String Q_VLAN_RELEASE_RUN = "UPDATE cloud.rl_vlan SET state = 'free', run_id = NULL, leased = NULL, quarantined = NULL, reason = NULL"
            + " WHERE run_id = ? AND state IN ('leased','quarantined')";
    private static final String Q_VLAN_QUARANTINE_RUN = "UPDATE cloud.rl_vlan SET state = 'quarantined', quarantined = ?, reason = ?"
            + " WHERE run_id = ? AND state IN ('leased','quarantined')";
    private static final String Q_VLAN_QUARANTINE_FREE = "UPDATE cloud.rl_vlan SET state = 'quarantined', run_id = ?, quarantined = ?, reason = ?"
            + " WHERE vlan = ? AND state = 'free'";
    private static final String Q_SCRIPT_BY_UUID = "SELECT " + SCRIPT_COLS + " FROM cloud.rl_script WHERE uuid = ? AND removed IS NULL";
    private static final String Q_SCRIPT_BY_NAME = "SELECT " + SCRIPT_COLS + " FROM cloud.rl_script WHERE name = ? AND removed IS NULL ORDER BY version DESC";
    private static final String Q_SCRIPT_ALL = "SELECT " + SCRIPT_COLS + " FROM cloud.rl_script WHERE removed IS NULL ORDER BY name, version DESC";
    private static final String Q_SCRIPT_LATEST = "SELECT " + SCRIPT_COLS + " FROM cloud.rl_script WHERE name = ? AND removed IS NULL ORDER BY version DESC LIMIT 1";
    private static final String Q_SCRIPT_VERSION = "SELECT " + SCRIPT_COLS + " FROM cloud.rl_script WHERE name = ? AND version = ? AND removed IS NULL";
    private static final String Q_SCRIPT_MAX = "SELECT MAX(version) AS v FROM cloud.rl_script WHERE name = ?";
    private static final String Q_SCRIPT_ADD = "INSERT INTO cloud.rl_script (uuid, name, version, description, interpreter, timeout_sec, body, created_by, created)"
            + " VALUES (?,?,?,?,?,?,?,?,?)";
    private static final String Q_SCRIPT_REMOVE = "UPDATE cloud.rl_script SET removed = ? WHERE name = ? AND removed IS NULL";

    private static VlanRow vlan(Row r) {
        VlanRow v = new VlanRow();
        v.id = r.lng("id", 0);
        v.uuid = r.str("uuid");
        v.vlan = r.integer("vlan", 0);
        v.state = r.str("state");
        v.runId = r.lng("run_id");
        v.runUuid = r.str("run_uuid");
        v.jobName = r.str("job_name");
        v.domainId = r.lng("domain_id");
        v.leased = r.instant("leased");
        v.quarantined = r.instant("quarantined");
        v.reason = r.str("reason");
        v.created = r.instant("created");
        return v;
    }

    private static ScriptRow script(Row r) {
        ScriptRow s = new ScriptRow();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.name = r.str("name");
        s.version = r.integer("version", 1);
        s.description = r.str("description");
        s.interpreter = r.str("interpreter");
        s.timeoutSec = r.integer("timeout_sec", 300);
        s.body = r.str("body");
        s.createdBy = r.str("created_by");
        s.created = r.instant("created");
        s.removed = r.instant("removed");
        return s;
    }

    @Override
    public List<VlanRow> listVlans(String state, String uuid) {
        List<Row> rows;
        if (uuid != null) {
            rows = RlDb.query(Q_VLAN_BY_UUID, uuid);
        } else if (state != null) {
            rows = RlDb.query(Q_VLAN_BY_STATE, state);
        } else {
            rows = RlDb.query(Q_VLAN_ALL);
        }
        List<VlanRow> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(vlan(r));
        }
        return out;
    }

    @Override
    public VlanRow findVlan(int vlan) {
        Row r = RlDb.queryOne(Q_VLAN_ONE, vlan);
        return r == null ? null : vlan(r);
    }

    @Override
    public void addVlan(int vlan, Instant now) {
        RlDb.insert(Q_VLAN_ADD, UUID.randomUUID().toString(), vlan, FREE, now);
    }

    @Override
    public boolean removeFreeVlan(int vlan) {
        return RlDb.update(Q_VLAN_REMOVE, vlan) == 1;
    }

    @Override
    public VlanRow lease(long runId, Instant now) {
        Row held = RlDb.queryOne(Q_VLAN_HELD, runId);
        if (held != null) {
            return vlan(held);
        }
        int n = RlDb.update(Q_VLAN_LEASE, runId, now);
        if (n == 0) {
            return null;
        }
        Row r = RlDb.queryOne(Q_VLAN_HELD, runId);
        return r == null ? null : vlan(r);
    }

    @Override
    public int freeStaleLeases() {
        return RlDb.update(Q_VLAN_STALE);
    }

    @Override
    public boolean holdsLease(long runId, int vlan) {
        Row r = RlDb.queryOne(Q_VLAN_HOLDS, runId, vlan);
        return r != null;
    }

    @Override
    public void release(long runId, int vlan) {
        if (vlan > 0) {
            RlDb.update(Q_VLAN_RELEASE_ONE, runId, vlan);
        } else {
            RlDb.update(Q_VLAN_RELEASE_RUN, runId);
        }
    }

    @Override
    public void quarantine(long runId, int vlan, String reason, Instant now) {
        int n = RlDb.update(Q_VLAN_QUARANTINE_RUN, now, reason, runId);
        if (n == 0 && vlan > 0) {
            RlDb.update(Q_VLAN_QUARANTINE_FREE, runId, now, reason, vlan);
        }
    }

    @Override
    public List<ScriptRow> listScripts(boolean allVersions, String name, String uuid) {
        List<Row> rows;
        if (uuid != null) {
            rows = RlDb.query(Q_SCRIPT_BY_UUID, uuid);
        } else if (name != null) {
            rows = RlDb.query(Q_SCRIPT_BY_NAME, name);
        } else {
            rows = RlDb.query(Q_SCRIPT_ALL);
        }
        List<ScriptRow> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Row r : rows) {
            ScriptRow s = script(r);
            if (allVersions || seen.add(s.name)) {
                out.add(s);
            }
        }
        return out;
    }

    @Override
    public ScriptRow findScript(String name, Integer version) {
        Row r;
        if (version == null) {
            r = RlDb.queryOne(Q_SCRIPT_LATEST, name);
        } else {
            r = RlDb.queryOne(Q_SCRIPT_VERSION, name, version);
        }
        return r == null ? null : script(r);
    }

    @Override
    public ScriptRow findScriptByUuid(String uuid) {
        Row r = RlDb.queryOne(Q_SCRIPT_BY_UUID, uuid);
        return r == null ? null : script(r);
    }

    @Override
    public int maxVersion(String name) {
        Row r = RlDb.queryOne(Q_SCRIPT_MAX, name);
        return r == null ? 0 : r.integer("v", 0);
    }

    @Override
    public void insertScript(ScriptRow s) {
        s.uuid = s.uuid == null ? UUID.randomUUID().toString() : s.uuid;
        s.id = RlDb.insert(Q_SCRIPT_ADD,
                s.uuid, s.name, s.version, s.description, s.interpreter, s.timeoutSec, s.body, s.createdBy, s.created);
    }

    @Override
    public void removeScript(String name, Instant now) {
        RlDb.update(Q_SCRIPT_REMOVE, now, name);
    }
}
