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
package org.apache.cloudstack.recoverylabs.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.recoverylabs.core.RlDb.Row;
import org.apache.cloudstack.recoverylabs.core.RlModel.HistoryRow;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;

/** The production {@link RlStore}: every statement is a prepared statement over {@link RlDb}, all times UTC. */
public class JdbcRlStore implements RlStore {

    // ---------------------------------------------------------------- sources

    private static Source source(Row r) {
        Source s = new Source();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.name = r.str("name");
        s.kind = r.str("kind");
        s.url = r.str("url");
        s.username = r.str("username");
        s.passwordEnc = r.str("password_enc");
        s.pveExtId = r.str("pve_plugin_ext_id");
        s.vspc = r.bool("vspc");
        s.maxConcurrentRestores = r.integer("max_concurrent_restores", 2);
        s.ccSite = r.str("cc_site");
        s.copyMethod = r.str("copy_method");
        s.copyRefreshed = r.instant("copy_refreshed");
        s.readiness = r.str("readiness");
        s.readinessDetail = r.str("readiness_detail");
        s.lastTested = r.instant("last_tested");
        s.created = r.instant("created");
        return s;
    }

    @Override
    public List<Source> listSources() {
        List<Source> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_source WHERE removed IS NULL ORDER BY id")) {
            out.add(source(r));
        }
        return out;
    }

    @Override
    public Source findSource(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_source WHERE removed IS NULL AND id = ?", id);
        return r == null ? null : source(r);
    }

    @Override
    public Source findSourceByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_source WHERE removed IS NULL AND uuid = ?", uuid);
        return r == null ? null : source(r);
    }

    @Override
    public long insertSource(Source s) {
        s.uuid = UUID.randomUUID().toString();
        s.created = Instant.now();
        s.id = RlDb.insert("INSERT INTO cloud.rl_source (uuid, name, kind, url, username, password_enc, pve_plugin_ext_id, vspc, max_concurrent_restores,"
                + " cc_site, copy_method, copy_refreshed, readiness, readiness_detail, last_tested, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                s.uuid, s.name, s.kind, s.url, s.username, s.passwordEnc, s.pveExtId, s.vspc, s.maxConcurrentRestores, s.ccSite, s.copyMethod,
                s.copyRefreshed, s.readiness, s.readinessDetail, s.lastTested, s.created);
        return s.id;
    }

    @Override
    public void saveSource(Source s) {
        RlDb.update("UPDATE cloud.rl_source SET name=?, kind=?, url=?, username=?, password_enc=?, pve_plugin_ext_id=?, vspc=?, max_concurrent_restores=?,"
                + " cc_site=?, copy_method=?, copy_refreshed=?, readiness=?, readiness_detail=?, last_tested=? WHERE id=?",
                s.name, s.kind, s.url, s.username, s.passwordEnc, s.pveExtId, s.vspc, s.maxConcurrentRestores, s.ccSite, s.copyMethod, s.copyRefreshed,
                s.readiness, s.readinessDetail, s.lastTested, s.id);
    }

    @Override
    public void deleteSource(long id) {
        RlDb.update("UPDATE cloud.rl_source SET removed = ? WHERE id = ?", Instant.now(), id);
    }

    @Override
    public boolean sourceInUse(long id) {
        Row r = RlDb.queryOne("SELECT COUNT(*) AS n FROM cloud.rl_job WHERE removed IS NULL AND source_id = ?", id);
        return r != null && r.lng("n", 0) > 0;
    }

    // ---------------------------------------------------------------- labs

    private static Lab lab(Row r) {
        Lab l = new Lab();
        l.id = r.lng("id", 0);
        l.uuid = r.str("uuid");
        l.name = r.str("name");
        l.targetId = r.lng("target_id");
        l.networkTemplate = r.str("network_template");
        l.maxVms = r.integer("max_vms", 10);
        l.maxVcpu = r.integer("max_vcpu", 16);
        l.maxRamGb = r.integer("max_ram_gb", 64);
        l.maxDiskGb = r.integer("max_disk_gb", 2000);
        l.maxConcurrentRuns = r.integer("max_concurrent_runs", 1);
        l.nodeAffinity = r.str("node_affinity");
        l.verifier = r.str("verifier");
        l.created = r.instant("created");
        return l;
    }

    @Override
    public List<Lab> listLabs() {
        List<Lab> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_lab WHERE removed IS NULL ORDER BY id")) {
            out.add(lab(r));
        }
        return out;
    }

    @Override
    public Lab findLab(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_lab WHERE removed IS NULL AND id = ?", id);
        return r == null ? null : lab(r);
    }

    @Override
    public Lab findLabByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_lab WHERE removed IS NULL AND uuid = ?", uuid);
        return r == null ? null : lab(r);
    }

    @Override
    public long insertLab(Lab l) {
        l.uuid = UUID.randomUUID().toString();
        l.created = Instant.now();
        l.id = RlDb.insert("INSERT INTO cloud.rl_lab (uuid, name, target_id, network_template, max_vms, max_vcpu, max_ram_gb, max_disk_gb,"
                + " max_concurrent_runs, node_affinity, verifier, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                l.uuid, l.name, l.targetId, l.networkTemplate, l.maxVms, l.maxVcpu, l.maxRamGb, l.maxDiskGb, l.maxConcurrentRuns, l.nodeAffinity,
                l.verifier, l.created);
        return l.id;
    }

    @Override
    public void saveLab(Lab l) {
        RlDb.update("UPDATE cloud.rl_lab SET name=?, target_id=?, network_template=?, max_vms=?, max_vcpu=?, max_ram_gb=?, max_disk_gb=?,"
                + " max_concurrent_runs=?, node_affinity=?, verifier=? WHERE id=?",
                l.name, l.targetId, l.networkTemplate, l.maxVms, l.maxVcpu, l.maxRamGb, l.maxDiskGb, l.maxConcurrentRuns, l.nodeAffinity, l.verifier, l.id);
    }

    @Override
    public void deleteLab(long id) {
        RlDb.update("UPDATE cloud.rl_lab SET removed = ? WHERE id = ?", Instant.now(), id);
    }

    @Override
    public boolean labInUse(long id) {
        Row r = RlDb.queryOne("SELECT COUNT(*) AS n FROM cloud.rl_job WHERE removed IS NULL AND lab_id = ?", id);
        return r != null && r.lng("n", 0) > 0;
    }

    // ---------------------------------------------------------------- jobs

    private static Job job(Row r) {
        Job j = new Job();
        j.id = r.lng("id", 0);
        j.uuid = r.str("uuid");
        j.name = r.str("name");
        j.domainId = r.lng("domain_id", 0);
        j.haloClientId = r.lng("halo_client_id");
        j.sourceId = r.lng("source_id", 0);
        j.labId = r.lng("lab_id", 0);
        j.restorePointPolicy = r.str("restore_point_policy");
        j.maxRpAgeHours = r.integer("max_rp_age_hours", 48);
        j.failurePolicy = r.str("failure_policy");
        j.haloNotes = r.str("halo_notes");
        Long ret = r.lng("retention_days");
        j.retentionDays = ret == null ? null : ret.intValue();
        j.state = r.str("state");
        j.created = r.instant("created");
        return j;
    }

    @Override
    public List<Job> listJobs() {
        List<Job> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_job WHERE removed IS NULL ORDER BY id")) {
            out.add(job(r));
        }
        return out;
    }

    @Override
    public Job findJob(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_job WHERE removed IS NULL AND id = ?", id);
        return r == null ? null : job(r);
    }

    @Override
    public Job findJobByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_job WHERE removed IS NULL AND uuid = ?", uuid);
        return r == null ? null : job(r);
    }

    @Override
    public long insertJob(Job j) {
        j.uuid = UUID.randomUUID().toString();
        j.created = Instant.now();
        j.id = RlDb.insert("INSERT INTO cloud.rl_job (uuid, name, domain_id, halo_client_id, source_id, lab_id, restore_point_policy, max_rp_age_hours,"
                + " failure_policy, halo_notes, retention_days, state, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                j.uuid, j.name, j.domainId, j.haloClientId, j.sourceId, j.labId, j.restorePointPolicy, j.maxRpAgeHours, j.failurePolicy, j.haloNotes,
                j.retentionDays, j.state, j.created);
        return j.id;
    }

    @Override
    public void saveJob(Job j) {
        RlDb.update("UPDATE cloud.rl_job SET name=?, domain_id=?, halo_client_id=?, source_id=?, lab_id=?, restore_point_policy=?, max_rp_age_hours=?,"
                + " failure_policy=?, halo_notes=?, retention_days=?, state=? WHERE id=?",
                j.name, j.domainId, j.haloClientId, j.sourceId, j.labId, j.restorePointPolicy, j.maxRpAgeHours, j.failurePolicy, j.haloNotes,
                j.retentionDays, j.state, j.id);
    }

    @Override
    public void deleteJob(long id) {
        RlDb.update("UPDATE cloud.rl_job SET removed = ? WHERE id = ?", Instant.now(), id);
    }

    private static JobVm jobVm(Row r) {
        JobVm v = new JobVm();
        v.id = r.lng("id", 0);
        v.uuid = r.str("uuid");
        v.jobId = r.lng("job_id", 0);
        v.name = r.str("name");
        v.backupObjectRef = r.str("backup_object_ref");
        v.bootGroup = r.integer("boot_group", 1);
        v.dependsOn = r.str("depends_on");
        v.required = r.bool("required");
        v.noAgent = r.bool("no_agent");
        v.hwProfile = r.str("hw_profile");
        v.testIp = r.str("test_ip");
        Long bt = r.lng("boot_timeout_min");
        v.bootTimeoutMin = bt == null ? null : bt.intValue();
        v.checks = r.str("checks");
        v.evidence = r.str("evidence");
        return v;
    }

    @Override
    public List<JobVm> jobVms(long jobId) {
        List<JobVm> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_job_vm WHERE job_id = ? ORDER BY boot_group, id", jobId)) {
            out.add(jobVm(r));
        }
        return out;
    }

    @Override
    public void replaceJobVms(long jobId, List<JobVm> vms) {
        RlDb.update("DELETE FROM cloud.rl_job_vm WHERE job_id = ?", jobId);
        for (JobVm v : vms) {
            v.uuid = UUID.randomUUID().toString();
            v.jobId = jobId;
            v.id = RlDb.insert("INSERT INTO cloud.rl_job_vm (uuid, job_id, name, backup_object_ref, boot_group, depends_on, required, no_agent, hw_profile,"
                    + " test_ip, boot_timeout_min, checks, evidence) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    v.uuid, jobId, v.name, v.backupObjectRef, v.bootGroup, v.dependsOn, v.required, v.noAgent, v.hwProfile, v.testIp, v.bootTimeoutMin,
                    v.checks, v.evidence);
        }
    }

    // ---------------------------------------------------------------- runs

    private static Run run(Row r) {
        Run x = new Run();
        x.id = r.lng("id", 0);
        x.uuid = r.str("uuid");
        x.jobId = r.lng("job_id", 0);
        x.domainId = r.lng("domain_id", 0);
        x.haloClientId = r.lng("halo_client_id");
        x.trigger = r.str("trigger_kind");
        x.startedBy = r.lng("started_by");
        x.phase = r.str("phase");
        x.status = r.str("status");
        x.result = r.str("result");
        Long vlan = r.lng("vlan");
        x.vlan = vlan == null ? null : vlan.intValue();
        x.worker = r.str("worker");
        x.verifierRef = r.str("verifier_ref");
        x.queued = r.instant("queued");
        x.started = r.instant("started");
        x.ended = r.instant("ended");
        x.msid = r.lng("msid");
        x.leaseUntil = r.instant("lease_until");
        x.deadline = r.instant("deadline");
        x.manifestSha256 = r.str("manifest_sha256");
        x.dryRun = r.bool("dry_run");
        x.policy = r.str("policy");
        x.cancelRequested = r.bool("cancel_requested");
        x.teardownIncomplete = r.bool("teardown_incomplete");
        x.released = r.bool("released");
        x.queueReason = r.str("queue_reason");
        x.message = r.str("message");
        return x;
    }

    @Override
    public long insertRun(Run x) {
        x.uuid = UUID.randomUUID().toString();
        if (x.queued == null) {
            x.queued = Instant.now();
        }
        x.id = RlDb.insert("INSERT INTO cloud.rl_run (uuid, job_id, domain_id, halo_client_id, trigger_kind, started_by, phase, status, result, queued,"
                + " dry_run, policy, queue_reason) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                x.uuid, x.jobId, x.domainId, x.haloClientId, x.trigger, x.startedBy, x.phase, x.status, x.result, x.queued, x.dryRun, x.policy,
                x.queueReason);
        return x.id;
    }

    @Override
    public Run findRun(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_run WHERE id = ?", id);
        return r == null ? null : run(r);
    }

    @Override
    public Run findRunByUuid(String uuid) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_run WHERE uuid = ?", uuid);
        return r == null ? null : run(r);
    }

    @Override
    public void saveRun(Run x) {
        RlDb.update("UPDATE cloud.rl_run SET phase=?, status=?, result=?, vlan=?, worker=?, verifier_ref=?, started=?, ended=?, msid=?, lease_until=?,"
                + " deadline=?, manifest_sha256=?, dry_run=?, teardown_incomplete=?, released=?, queue_reason=?, message=? WHERE id=?",
                x.phase, x.status, x.result, x.vlan, x.worker, x.verifierRef, x.started, x.ended, x.msid, x.leaseUntil, x.deadline, x.manifestSha256,
                x.dryRun, x.teardownIncomplete, x.released, x.queueReason, x.message, x.id);
    }

    @Override
    public void requestCancel(long runId) {
        RlDb.update("UPDATE cloud.rl_run SET cancel_requested = 1 WHERE id = ?", runId);
    }

    @Override
    public void renewLease(long runId, long msid, Instant until) {
        RlDb.update("UPDATE cloud.rl_run SET lease_until = ? WHERE id = ? AND msid = ? AND phase <> 'DONE'", until, runId, msid);
    }

    @Override
    public List<Run> listRuns(Long jobId, Long domainId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.rl_run WHERE 1=1");
        List<Object> p = new ArrayList<>();
        if (jobId != null) {
            sql.append(" AND job_id = ?");
            p.add(jobId);
        }
        if (domainId != null) {
            sql.append(" AND domain_id = ?");
            p.add(domainId);
        }
        sql.append(" ORDER BY id DESC LIMIT ").append(Math.max(1, Math.min(limit, 5000)));
        List<Run> out = new ArrayList<>();
        for (Row r : RlDb.query(sql.toString(), p.toArray())) {
            out.add(run(r));
        }
        return out;
    }

    @Override
    public List<Run> activeRuns() {
        List<Run> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_run WHERE phase <> 'DONE' ORDER BY id")) {
            out.add(run(r));
        }
        return out;
    }

    @Override
    public List<Run> terminalRunsWithOpenResources() {
        List<Run> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_run x WHERE x.phase = 'DONE' AND ((x.teardown_incomplete = 1 AND x.released = 0) OR EXISTS"
                + " (SELECT 1 FROM cloud.rl_resource q WHERE q.run_id = x.id AND q.state <> 'deleted')) ORDER BY x.id")) {
            out.add(run(r));
        }
        return out;
    }

    private static RunVm runVm(Row r) {
        RunVm v = new RunVm();
        v.id = r.lng("id", 0);
        v.uuid = r.str("uuid");
        v.runId = r.lng("run_id", 0);
        v.jobVmId = r.lng("job_vm_id", 0);
        v.name = r.str("name");
        v.bootGroup = r.integer("boot_group", 1);
        v.required = r.bool("required");
        v.rpId = r.str("rp_id");
        v.rpTime = r.instant("rp_time");
        v.rpoAgeSec = r.lng("rpo_age_sec");
        v.restoreSessionId = r.str("restore_session_id");
        v.labVmid = r.str("lab_vmid");
        v.labNode = r.str("lab_node");
        v.state = r.str("state");
        v.checksJson = r.str("checks_json");
        v.screenshotEvidenceId = r.str("screenshot_evidence_id");
        v.fileEvidenceIds = r.str("file_evidence_ids");
        Long bs = r.lng("boot_seconds");
        v.bootSeconds = bs == null ? null : bs.intValue();
        v.warnings = r.str("warnings");
        v.error = r.str("error");
        return v;
    }

    @Override
    public long insertRunVm(RunVm v) {
        v.uuid = UUID.randomUUID().toString();
        v.id = RlDb.insert("INSERT INTO cloud.rl_run_vm (uuid, run_id, job_vm_id, name, boot_group, required, state) VALUES (?,?,?,?,?,?,?)",
                v.uuid, v.runId, v.jobVmId, v.name, v.bootGroup, v.required, v.state);
        return v.id;
    }

    @Override
    public void saveRunVm(RunVm v) {
        RlDb.update("UPDATE cloud.rl_run_vm SET rp_id=?, rp_time=?, rpo_age_sec=?, restore_session_id=?, lab_vmid=?, lab_node=?, state=?, checks_json=?,"
                + " screenshot_evidence_id=?, file_evidence_ids=?, boot_seconds=?, warnings=?, error=? WHERE id=?",
                v.rpId, v.rpTime, v.rpoAgeSec, v.restoreSessionId, v.labVmid, v.labNode, v.state, v.checksJson, v.screenshotEvidenceId,
                v.fileEvidenceIds, v.bootSeconds, v.warnings, v.error, v.id);
    }

    @Override
    public List<RunVm> runVms(long runId) {
        List<RunVm> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_run_vm WHERE run_id = ? ORDER BY boot_group, id", runId)) {
            out.add(runVm(r));
        }
        return out;
    }

    // ---------------------------------------------------------------- resources

    private static ResourceRow resourceRow(Row r) {
        ResourceRow x = new ResourceRow();
        x.id = r.lng("id", 0);
        x.runId = r.lng("run_id", 0);
        x.kind = r.str("kind");
        x.extRef = r.str("ext_ref");
        x.state = r.str("state");
        x.detail = r.str("detail");
        x.created = r.instant("created");
        return x;
    }

    @Override
    public long insertResource(long runId, String kind, String extRef) {
        Instant now = Instant.now();
        return RlDb.insert("INSERT INTO cloud.rl_resource (run_id, kind, ext_ref, state, created, updated) VALUES (?,?,?,?,?,?)",
                runId, kind, extRef, "intended", now, now);
    }

    @Override
    public void setResourceState(long id, String state, String detail) {
        RlDb.update("UPDATE cloud.rl_resource SET state = ?, detail = ?, updated = ? WHERE id = ?", state, detail, Instant.now(), id);
    }

    @Override
    public ResourceRow resource(long id) {
        Row r = RlDb.queryOne("SELECT * FROM cloud.rl_resource WHERE id = ?", id);
        return r == null ? null : resourceRow(r);
    }

    @Override
    public List<ResourceRow> openResources(long runId) {
        List<ResourceRow> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_resource WHERE run_id = ? AND state <> 'deleted' ORDER BY id", runId)) {
            out.add(resourceRow(r));
        }
        return out;
    }

    // ---------------------------------------------------------------- history and alert state

    @Override
    public void addHistory(HistoryRow h) {
        h.uuid = UUID.randomUUID().toString();
        h.created = h.created == null ? Instant.now() : h.created;
        RlDb.insert("INSERT INTO cloud.rl_history (uuid, resource_type, resource_uuid, event_type, description, user_id, created) VALUES (?,?,?,?,?,?,?)",
                h.uuid, h.resourceType, h.resourceUuid, h.eventType, h.description, h.userId, h.created);
    }

    @Override
    public List<HistoryRow> listHistory(String resourceType, String resourceUuid, int limit) {
        List<HistoryRow> out = new ArrayList<>();
        for (Row r : RlDb.query("SELECT * FROM cloud.rl_history WHERE resource_type = ? AND resource_uuid = ? ORDER BY id DESC LIMIT "
                + Math.max(1, Math.min(limit, 1000)), resourceType, resourceUuid)) {
            HistoryRow h = new HistoryRow();
            h.id = r.lng("id", 0);
            h.uuid = r.str("uuid");
            h.resourceType = r.str("resource_type");
            h.resourceUuid = r.str("resource_uuid");
            h.eventType = r.str("event_type");
            h.description = r.str("description");
            h.userId = r.lng("user_id");
            h.created = r.instant("created");
            out.add(h);
        }
        return out;
    }

    @Override
    public String alertState(String key) {
        Row r = RlDb.queryOne("SELECT state FROM cloud.rl_alert_state WHERE alert_key = ?", key);
        return r == null ? null : r.str("state");
    }

    @Override
    public void setAlertState(String key, String state, Instant when) {
        RlDb.update("INSERT INTO cloud.rl_alert_state (alert_key, state, updated) VALUES (?,?,?) ON DUPLICATE KEY UPDATE state = VALUES(state),"
                + " updated = VALUES(updated)", key, state, when);
    }
}
