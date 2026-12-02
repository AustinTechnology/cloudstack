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
package org.apache.cloudstack.recoverylabs.evidence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.StoreRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;

/** Plain JDBC over {@link RlDb} (which owns the transaction handling), like the core store. */
public class JdbcEvidenceRepo implements EvidenceRepo {

    private static WorkerRow worker(Row r) {
        WorkerRow w = new WorkerRow();
        w.id = r.lng("id", 0);
        w.uuid = r.str("uuid");
        w.name = r.str("name");
        w.host = r.str("host");
        w.port = r.integer("port", 22);
        w.sshUser = r.str("ssh_user");
        w.privateKeyEnc = r.str("private_key_enc");
        w.publicKey = r.str("public_key");
        w.hostKey = r.str("host_key");
        w.pyzSha256 = r.str("pyz_sha256");
        w.runningPyzSha256 = r.str("running_pyz_sha256");
        w.state = r.str("state");
        w.lastResult = r.str("last_result");
        w.lastTested = r.instant("last_tested");
        w.capabilities = r.str("capabilities");
        w.created = r.instant("created");
        return w;
    }

    @Override
    public List<WorkerRow> listWorkers() {
        List<WorkerRow> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_worker WHERE removed IS NULL ORDER BY id")) {
            out.add(worker(r));
        }
        return out;
    }

    @Override
    public WorkerRow findWorker(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_worker WHERE removed IS NULL AND id = ?", id);
        return r == null ? null : worker(r);
    }

    @Override
    public WorkerRow findWorkerByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_worker WHERE removed IS NULL AND uuid = ?", uuid);
        return r == null ? null : worker(r);
    }

    @Override
    public long insertWorker(WorkerRow w) {
        w.uuid = UUID.randomUUID().toString();
        w.created = Instant.now();
        w.id = RlDb.insert("INSERT INTO cloud.rl_worker (uuid, name, host, port, ssh_user, private_key_enc, public_key, host_key, pyz_sha256, state, created)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                w.uuid, w.name, w.host, w.port, w.sshUser, w.privateKeyEnc, w.publicKey, w.hostKey, w.pyzSha256, w.state, w.created);
        return w.id;
    }

    @Override
    public void saveWorker(WorkerRow w) {
        RlDb.update("UPDATE cloud.rl_worker SET name=?, host=?, port=?, ssh_user=?, host_key=?, pyz_sha256=?, running_pyz_sha256=?, state=?, last_result=?,"
                + " last_tested=?, capabilities=? WHERE id=?",
                w.name, w.host, w.port, w.sshUser, w.hostKey, w.pyzSha256, w.runningPyzSha256, w.state, w.lastResult, w.lastTested, w.capabilities, w.id);
    }

    @Override
    public void deleteWorker(long id) {
        RlDb.update("UPDATE cloud.rl_worker SET removed = ?, private_key_enc = NULL WHERE id = ?", Instant.now(), id);
    }

    private static EvidenceRow evidence(Row r) {
        EvidenceRow e = new EvidenceRow();
        e.id = r.lng("id", 0);
        e.uuid = r.str("uuid");
        e.runId = r.lng("run_id");
        e.runUuid = r.str("run_uuid");
        e.domainId = r.lng("domain_id", 0);
        e.vmName = r.str("vm_name");
        e.kind = r.str("kind");
        e.name = r.str("name");
        e.objectKey = r.str("object_key");
        e.sha256 = r.str("sha256");
        e.size = r.lng("size", 0);
        e.contentType = r.str("content_type");
        e.method = r.str("method");
        e.meta = r.str("meta");
        e.captured = r.instant("captured");
        e.created = r.instant("created");
        e.purged = r.instant("purged");
        return e;
    }

    @Override
    public long insertEvidence(EvidenceRow e) {
        e.uuid = e.uuid == null ? UUID.randomUUID().toString() : e.uuid;
        e.created = Instant.now();
        e.id = RlDb.insert("INSERT INTO cloud.rl_evidence (uuid, run_id, run_uuid, domain_id, vm_name, kind, name, object_key, sha256, size, content_type,"
                + " method, meta, captured, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                e.uuid, e.runId, e.runUuid, e.domainId, e.vmName, e.kind, e.name, e.objectKey, e.sha256, e.size, e.contentType, e.method, e.meta,
                e.captured, e.created);
        return e.id;
    }

    @Override
    public EvidenceRow findEvidenceByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_evidence WHERE uuid = ?", uuid);
        return r == null ? null : evidence(r);
    }

    @Override
    public List<EvidenceRow> listEvidenceOfRun(String runUuid, String vmName) {
        List<Row> rows = vmName == null
                ? RlDb.query("SELECT * FROM cloud.rl_evidence WHERE run_uuid = ? ORDER BY id", runUuid)
                : RlDb.query("SELECT * FROM cloud.rl_evidence WHERE run_uuid = ? AND vm_name = ? ORDER BY id", runUuid, vmName);
        List<EvidenceRow> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(evidence(r));
        }
        return out;
    }

    @Override
    public List<EvidenceRow> liveEvidenceOfRun(long runId) {
        List<EvidenceRow> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_evidence WHERE run_id = ? AND purged IS NULL ORDER BY id", runId)) {
            out.add(evidence(r));
        }
        return out;
    }

    @Override
    public List<Long> runsWithLiveEvidence() {
        List<Long> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT DISTINCT run_id FROM cloud.rl_evidence WHERE purged IS NULL AND run_id IS NOT NULL ORDER BY run_id")) {
            out.add(r.lng("run_id", 0));
        }
        return out;
    }

    @Override
    public void markPurged(long id) {
        RlDb.update("UPDATE cloud.rl_evidence SET purged = ? WHERE id = ?", Instant.now(), id);
    }

    @Override
    public StoreRow loadStore() {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_evidence_store WHERE id = 1");
        if (r == null) {
            return null;
        }
        StoreRow s = new StoreRow();
        s.endpoint = r.str("endpoint");
        s.publicEndpoint = r.str("public_endpoint");
        s.region = r.str("region");
        s.validateSsl = r.bool("validate_ssl");
        s.accessKeyEnc = r.str("access_key_enc");
        s.secretKeyEnc = r.str("secret_key_enc");
        s.lastResult = r.str("last_result");
        s.lastTested = r.instant("last_tested");
        s.updated = r.instant("updated");
        return s;
    }

    @Override
    public void saveStore(StoreRow s) {
        s.updated = Instant.now();
        int n = RlDb.update("UPDATE cloud.rl_evidence_store SET endpoint=?, public_endpoint=?, region=?, validate_ssl=?, access_key_enc=?, secret_key_enc=?,"
                + " last_result=?, last_tested=?, updated=? WHERE id = 1",
                s.endpoint, s.publicEndpoint, s.region, s.validateSsl, s.accessKeyEnc, s.secretKeyEnc, s.lastResult, s.lastTested, s.updated);
        if (n == 0) {
            RlDb.update("INSERT INTO cloud.rl_evidence_store (id, endpoint, public_endpoint, region, validate_ssl, access_key_enc, secret_key_enc, last_result,"
                    + " last_tested, updated) VALUES (1,?,?,?,?,?,?,?,?,?)",
                    s.endpoint, s.publicEndpoint, s.region, s.validateSsl, s.accessKeyEnc, s.secretKeyEnc, s.lastResult, s.lastTested, s.updated);
        }
    }
}
