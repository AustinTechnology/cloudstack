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
package org.apache.cloudstack.recoverylabs.restore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;

/** Plain JDBC over {@link RlDb}, as the core store does. Every statement is listed in {@code tools/sql_audit_restore.py} and EXPLAINed by db_check_restore.sh. */
public class JdbcTargetStore implements TargetStore {

    private static TargetRow row(Row r) {
        TargetRow t = new TargetRow();
        t.id = r.lng("id", 0);
        t.uuid = r.str("uuid");
        t.name = r.str("name");
        t.kind = r.str("kind");
        t.clusterId = r.lng("cluster_id");
        t.pveApi = r.str("pve_api");
        t.tokenId = r.str("token_id");
        t.tokenSecretEnc = r.str("tokensecret_enc");
        t.validateSsl = r.bool("validate_ssl");
        t.pool = r.str("pool");
        t.vmidMin = r.integer("vmid_min", 990000);
        t.vmidMax = r.integer("vmid_max", 990999);
        t.tag = r.str("tag");
        t.bridge = r.str("bridge");
        t.stagingStorage = r.str("staging_storage");
        t.restoreStorage = r.str("restore_storage");
        t.verifierTemplate = r.str("verifier_template");
        t.workerId = r.lng("worker_id");
        t.maxConcurrentRuns = r.integer("max_concurrent_runs", 2);
        t.readiness = r.str("readiness");
        t.readinessDetail = r.str("readiness_detail");
        t.lastTested = r.instant("last_tested");
        t.created = r.instant("created");
        return t;
    }

    @Override
    public List<TargetRow> list() {
        List<TargetRow> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_target WHERE removed IS NULL ORDER BY id")) {
            out.add(row(r));
        }
        return out;
    }

    @Override
    public TargetRow find(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_target WHERE id = ? AND removed IS NULL", id);
        return r == null ? null : row(r);
    }

    @Override
    public TargetRow findByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_target WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : row(r);
    }

    @Override
    public long insert(TargetRow t) {
        t.uuid = UUID.randomUUID().toString();
        t.created = Instant.now();
        t.id = RlDb.insert("INSERT INTO cloud.rl_target (uuid, name, kind, cluster_id, pve_api, token_id, tokensecret_enc, validate_ssl, pool, vmid_min, vmid_max,"
                + " tag, bridge, staging_storage, restore_storage, verifier_template, worker_id, max_concurrent_runs, readiness, readiness_detail, last_tested, created)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                t.uuid, t.name, t.kind, t.clusterId, t.pveApi, t.tokenId, t.tokenSecretEnc, t.validateSsl, t.pool, t.vmidMin, t.vmidMax, t.tag, t.bridge,
                t.stagingStorage, t.restoreStorage, t.verifierTemplate, t.workerId, t.maxConcurrentRuns, t.readiness, t.readinessDetail, t.lastTested, t.created);
        return t.id;
    }

    @Override
    public void save(TargetRow t) {
        RlDb.update("UPDATE cloud.rl_target SET name=?, kind=?, cluster_id=?, pve_api=?, token_id=?, tokensecret_enc=?, validate_ssl=?, pool=?, vmid_min=?, vmid_max=?,"
                + " tag=?, bridge=?, staging_storage=?, restore_storage=?, verifier_template=?, worker_id=?, max_concurrent_runs=?, readiness=?, readiness_detail=?,"
                + " last_tested=? WHERE id=?",
                t.name, t.kind, t.clusterId, t.pveApi, t.tokenId, t.tokenSecretEnc, t.validateSsl, t.pool, t.vmidMin, t.vmidMax, t.tag, t.bridge, t.stagingStorage,
                t.restoreStorage, t.verifierTemplate, t.workerId, t.maxConcurrentRuns, t.readiness, t.readinessDetail, t.lastTested, t.id);
    }

    @Override
    public void delete(long id) {
        RlDb.update("UPDATE cloud.rl_target SET removed = ?, tokensecret_enc = NULL WHERE id = ?", Instant.now(), id);
    }

    @Override
    public Long workerIdByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT id FROM cloud.rl_worker WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : r.lng("id");
    }

    @Override
    public String workerUuid(long id) {
        Row r = RlDb.queryOne("SELECT uuid FROM cloud.rl_worker WHERE id = ?", id);
        return r == null ? null : r.str("uuid");
    }

    @Override
    public boolean inUse(long id) {
        Row r = RlDb.queryOne("SELECT COUNT(*) AS n FROM cloud.rl_lab WHERE target_id = ? AND removed IS NULL", id);
        return r != null && r.lng("n", 0) > 0;
    }
}
