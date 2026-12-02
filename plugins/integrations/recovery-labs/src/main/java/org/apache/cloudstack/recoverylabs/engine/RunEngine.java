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
package org.apache.cloudstack.recoverylabs.engine;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;

import org.apache.cloudstack.recoverylabs.core.JobSpecs;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.core.Redact;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.engine.StatusRules.VmOutcome;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlAlerts;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Status;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.VmState;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Readiness;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreStatus;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VerifierRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VmSpec;
import org.apache.cloudstack.recoverylabs.spi.RunListener;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The run engine (DESIGN 4): admission of queued runs and the persisted step machine that executes one run.
 *
 * <p>A run goes QUEUED, ADMITTED, PREPARING, RESTORING, ISOLATING, BOOT_GROUP, EVIDENCE, TEARDOWN, REPORTING, DONE. TEARDOWN is always attempted
 * (after success, failure, cancel, the deadline). The engine knows nothing about Veeam, Proxmox or the guest: every external action goes through
 * the interfaces of {@code org.apache.cloudstack.recoverylabs.spi}, which the restore, sandbox and evidence lanes implement.
 *
 * <p>Restart behaviour: a run in flight when the management server stops is not resumed mid-phase (the handles live in memory); {@link #recover}
 * queues again what had not started and drives the rest to teardown with result Error. Resuming polling phases needs a driver-side
 * {@code reattach}, which is lane work (DESIGN 4.1 allows teardown for phases that are not idempotent).
 */
public class RunEngine {
    private static final Logger LOG = LogManager.getLogger(RunEngine.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Control-flow exceptions. */
    private static final class CancelledException extends RuntimeException {
        CancelledException() {
            super("Cancelled", null, false, false);
        }
    }

    private static final class DeadlineException extends RuntimeException {
        DeadlineException() {
            super("The run reached its deadline", null, false, false);
        }
    }

    /** The in-memory state of a VM during a run. */
    private static final class VmCtx {
        JobVm job;
        RunVm row;
        VmSpec spec;
        List<CheckSpec> checks;
        RestoreHandle handle;
        LabVmRef lab;
        RestoreDriver driver;
        Instant bootStart;
        final Map<Integer, CheckResult> last = new LinkedHashMap<>();
        final List<String> warnings = new ArrayList<>();
        final List<String> evidenceIds = new ArrayList<>();
        boolean hardFail;
    }

    private static final class Ctx {
        Run run;
        RunRef ref;
        Job job;
        Lab lab;
        Source source;
        SourceRef sourceRef;
        TargetRef target;
        VlanLease lease;
        VerifierRef verifier;
        List<VmCtx> vms = new ArrayList<>();
        final List<StoredRef> stored = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
    }

    private final RlStore store;
    private final RlServices services;
    private final EngineSettings settings;
    private final HistoryService history;
    private final RlAlerts alerts;
    private final ResourceLog resourceLog;
    private final ResourceReaping reaping;
    private final Clock clock;
    private final long msid;
    private final UnaryOperator<String> decrypt;
    private final Executor executor;
    /** Replaced by tests so a run does not really wait between polls. */
    private Sleeper sleeper = Thread::sleep;

    /** A sleep that can be skipped in tests. */
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public RunEngine(RlStore store, RlServices services, EngineSettings settings, HistoryService history, RlAlerts alerts, ResourceLog resourceLog,
            Clock clock, long msid, UnaryOperator<String> decrypt, Executor executor) {
        this.store = store;
        this.services = services;
        this.settings = settings;
        this.history = history;
        this.alerts = alerts;
        this.resourceLog = resourceLog;
        this.reaping = new ResourceReaping(store, services);
        this.clock = clock;
        this.msid = msid;
        this.decrypt = decrypt;
        this.executor = executor;
    }

    public void setSleeper(Sleeper s) {
        this.sleeper = s;
    }

    public ResourceReaping reaping() {
        return reaping;
    }

    // ================================================================ admission

    /** One scheduler tick: renew the leases this server holds, then admit queued runs, oldest first. */
    public void tick() {
        EngineSettings cfg = settings.current();
        Instant now = clock.instant();
        List<Run> active = store.activeRuns();
        for (Run r : active) {
            if (r.msid != null && r.msid == msid && !Phase.QUEUED.name().equals(r.phase)) {
                store.renewLease(r.id, msid, now.plusSeconds(cfg.leaseSeconds));
            }
        }
        for (Run r : active) {
            if (!Phase.QUEUED.name().equals(r.phase)) {
                continue;
            }
            try {
                admitOne(r, cfg, store.activeRuns());
            } catch (RuntimeException e) {
                LOG.warn("Admission of run {} failed: {}", r.uuid, e.getMessage());
                setQueueReason(r, "Input required: " + e.getMessage(), true);
            }
        }
    }

    private void admitOne(Run listed, EngineSettings cfg, List<Run> all) {
        Run r = store.findRun(listed.id);
        if (r == null || !Phase.QUEUED.name().equals(r.phase)) {
            return;
        }
        Job job = store.findJob(r.jobId);
        if (job == null) {
            failBeforeStart(r, "The verification job no longer exists");
            return;
        }
        Lab lab = store.findLab(job.labId);
        Source source = store.findSource(job.sourceId);
        if (lab == null || source == null) {
            failBeforeStart(r, "The lab or the source of the job no longer exists");
            return;
        }
        TargetRef target = lab.targetId == null ? null : services.catalog().find(lab.targetId);
        if (target == null) {
            setQueueReason(r, "Input required: the lab has no usable target (restore lane not installed, or the target was removed)", true);
            return;
        }
        List<JobVm> vms = store.jobVms(job.id);
        RestoreDriver driver = null;
        for (JobVm v : vms) {
            RestoreDriver d = services.driverFor(SourceKind.parse(source.kind), target.kind, platformOf(v));
            if (d == null) {
                setQueueReason(r, "Input required: no restore driver supports " + source.kind + " to " + target.kind + " for " + v.name, true);
                return;
            }
            driver = d;
        }
        SourceRef sref = sourceRef(source);
        if (!cfg.mode.equalsIgnoreCase("dryrun") && !r.dryRun && driver != null) {
            Readiness ready = driver.ready(sref, target);
            if (!ready.ready) {
                setQueueReason(r, "Input required: target not ready: " + String.join("; ", ready.reasons), true);
                return;
            }
        }
        Admission.Limits l = new Admission.Limits();
        l.maxConcurrentRuns = cfg.maxConcurrentRuns;
        l.ramFactor = cfg.ramFactor;
        l.reserve = Admission.Reserve.parse(cfg.failoverReserve);
        l.labMaxVms = lab.maxVms;
        l.labMaxVcpu = lab.maxVcpu;
        l.labMaxRamGb = lab.maxRamGb;
        l.labMaxDiskGb = lab.maxDiskGb;
        l.labMaxConcurrentRuns = lab.maxConcurrentRuns;
        l.targetMaxConcurrentRuns = target.maxConcurrentRuns;
        l.sourceMaxConcurrentRestores = source.maxConcurrentRestores;
        Admission.Demand d = demand(vms);
        Admission.Snapshot s = new Admission.Snapshot();
        for (Run x : all) {
            if (Phase.QUEUED.name().equals(x.phase) || x.id == r.id) {
                continue;
            }
            s.running++;
            Job xj = store.findJob(x.jobId);
            if (xj != null) {
                Lab xl = store.findLab(xj.labId);
                if (xl != null && xl.id == lab.id) {
                    s.runningOnLab++;
                }
                if (xl != null && java.util.Objects.equals(xl.targetId, lab.targetId)) {
                    s.runningOnTarget++;
                }
                if (xj.sourceId == source.id) {
                    s.restoresInFlightOnSource += store.runVms(x.id).size();
                }
            }
        }
        s.capacity = d.vms > 0 && !r.dryRun ? safeCapacity(target) : null;
        Admission.Decision dec = Admission.decide(l, d, s);
        if (dec.reject) {
            failBeforeStart(r, dec.reason);
            return;
        }
        if (!dec.admit) {
            setQueueReason(r, dec.reason, false);
            return;
        }
        Instant now = clock.instant();
        r.phase = Phase.ADMITTED.name();
        r.queueReason = null;
        r.msid = msid;
        r.leaseUntil = now.plusSeconds(cfg.leaseSeconds);
        r.deadline = now.plus(Duration.ofMinutes(cfg.runMaxMinutes));
        r.status = Status.IN_PROGRESS.label();
        if ("dryrun".equalsIgnoreCase(cfg.mode)) {
            r.dryRun = true;
        }
        store.saveRun(r);
        history.record("run", r.uuid, "ADMITTED", "Run admitted", null);
        final long id = r.id;
        executor.execute(() -> execute(id));
    }

    private TargetCapacity safeCapacity(TargetRef t) {
        try {
            return services.catalog().capacity(t);
        } catch (RuntimeException e) {
            LOG.debug("Capacity of {} unreadable: {}", t.name, e.getMessage());
            return null;
        }
    }

    static Admission.Demand demand(List<JobVm> vms) {
        Admission.Demand d = new Admission.Demand();
        for (JobVm v : vms) {
            Map<String, String> hw = JobSpecs.hwProfile(v);
            d.vms++;
            d.vcpu += intOf(hw.get("cores"), 2);
            d.ramMb += intOf(hw.get("ram_mb"), 4096);
            d.diskGb += intOf(hw.get("disk_gb"), 0);
        }
        return d;
    }

    private static int intOf(String s, int dflt) {
        try {
            return s == null ? dflt : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return dflt;
        }
    }

    private static BackupPlatform platformOf(JobVm v) {
        String p = JobSpecs.hwProfile(v).get("platform");
        if (p == null) {
            return BackupPlatform.PROXMOX;
        }
        return BackupPlatform.fromPlatformName(p);
    }

    private void setQueueReason(Run r, String reason, boolean blocked) {
        String text = StringUtils.abbreviate(reason, 500);
        boolean changed = !text.equals(r.queueReason);
        r.queueReason = text;
        r.status = blocked ? Status.INPUT_REQUIRED.label() : Status.IN_PROGRESS.label();
        store.saveRun(r);
        if (changed) {
            history.record("run", r.uuid, "QUEUED", text, null);
        }
    }

    private void failBeforeStart(Run r, String why) {
        r.phase = Phase.DONE.name();
        r.result = Result.ERROR.label();
        r.message = StringUtils.abbreviate(why, 1000);
        r.ended = clock.instant();
        r.queueReason = null;
        r.status = Status.FAILED.label();
        store.saveRun(r);
        history.record("run", r.uuid, "DONE", "Not started: " + why, null);
    }

    private SourceRef sourceRef(Source s) {
        SourceRef x = new SourceRef();
        x.id = s.id;
        x.uuid = s.uuid;
        x.name = s.name;
        x.kind = SourceKind.parse(s.kind);
        x.url = s.url;
        x.username = s.username;
        x.password = s.passwordEnc == null ? null : decrypt.apply(s.passwordEnc);
        x.pveExtId = s.pveExtId;
        x.maxConcurrentRestores = s.maxConcurrentRestores;
        return x;
    }

    // ================================================================ recovery after a management-server restart

    /** Called once at start. Runs this server (or a dead one) left in flight are re-queued or driven to teardown. */
    public void recover() {
        Instant now = clock.instant();
        for (Run r : store.activeRuns()) {
            boolean mine = r.msid != null && r.msid == msid;
            boolean expired = r.leaseUntil == null || r.leaseUntil.isBefore(now);
            if (!mine && !expired) {
                continue;
            }
            Phase p = Phase.valueOf(r.phase);
            if (p == Phase.QUEUED) {
                continue;
            }
            if (p == Phase.ADMITTED) {
                r.phase = Phase.QUEUED.name();
                r.msid = null;
                r.leaseUntil = null;
                store.saveRun(r);
                history.record("run", r.uuid, "REQUEUED", "Management server restarted before the run started", null);
                continue;
            }
            history.record("run", r.uuid, "RESTART", "Management server restarted during " + p + ": tearing the run down", null);
            teardownOnly(r.id, "The management server restarted while the run was in progress");
        }
    }

    /** Tears down a run that has no in-memory state (after a restart) and closes it as Error. */
    public void teardownOnly(long runId, String message) {
        Run r = store.findRun(runId);
        if (r == null || Phase.DONE.name().equals(r.phase)) {
            return;
        }
        Ctx c = new Ctx();
        c.run = r;
        c.ref = ref(r);
        c.job = store.findJob(r.jobId);
        setPhase(c, Phase.TEARDOWN);
        boolean complete = teardownRows(c);
        finish(c, Result.ERROR, message, complete);
    }

    // ================================================================ one run

    /** Runs one admitted run to the end, on the calling thread. Never throws. */
    public void execute(long runId) {
        Run run = store.findRun(runId);
        if (run == null || Phase.DONE.name().equals(run.phase)) {
            return;
        }
        Ctx c = new Ctx();
        c.run = run;
        c.ref = ref(run);
        Result result;
        String message = null;
        try {
            load(c);
            result = runPhases(c);
        } catch (CancelledException e) {
            result = Result.CANCELLED;
            message = "Cancelled by request";
        } catch (DeadlineException e) {
            result = Result.ERROR;
            message = e.getMessage();
        } catch (RuntimeException e) {
            LOG.warn("Run {} failed: {}", run.uuid, e.toString());
            result = Result.ERROR;
            message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        if (Thread.currentThread().isInterrupted()) {
            // The management server is stopping (its executor interrupts this thread), so a teardown here cannot wait for Proxmox and would only
            // quarantine the VLAN with a misleading "Cancelled by request" (seen in L1). Leave the run as it is: recover() at the next start tears it
            // down and closes it as Error.
            LOG.info("Run {} interrupted in {} (management server stopping); the next start tears it down", run.uuid, c.run.phase);
            return;
        }
        boolean complete = true;
        try {
            setPhase(c, Phase.TEARDOWN);
            complete = teardown(c);
        } catch (RuntimeException e) {
            LOG.warn("Teardown of run {} threw: {}", run.uuid, e.toString());
            complete = false;
        }
        finish(c, result, message, complete);
    }

    private RunRef ref(Run r) {
        return new RunRef(r.id, r.uuid, r.jobId, r.domainId, r.haloClientId, r.trigger, r.dryRun);
    }

    private void load(Ctx c) {
        c.job = store.findJob(c.run.jobId);
        if (c.job == null) {
            throw new IllegalStateException("The verification job no longer exists");
        }
        c.lab = store.findLab(c.job.labId);
        c.source = store.findSource(c.job.sourceId);
        if (c.lab == null || c.source == null) {
            throw new IllegalStateException("The lab or the source of the job no longer exists");
        }
        c.sourceRef = sourceRef(c.source);
        c.target = c.lab.targetId == null ? null : services.catalog().find(c.lab.targetId);
        c.run.started = clock.instant();
        List<RunVm> existing = store.runVms(c.run.id);
        for (JobVm jv : store.jobVms(c.job.id)) {
            VmCtx v = new VmCtx();
            v.job = jv;
            for (RunVm e : existing) {
                if (e.jobVmId == jv.id) {
                    v.row = e;
                }
            }
            if (v.row == null) {
                v.row = new RunVm();
                v.row.runId = c.run.id;
                v.row.jobVmId = jv.id;
                v.row.name = jv.name;
                v.row.bootGroup = jv.bootGroup;
                v.row.required = jv.required;
                store.insertRunVm(v.row);
            }
            v.spec = new VmSpec();
            v.spec.jobVmId = jv.id;
            v.spec.name = jv.name;
            v.spec.backupObjectRef = jv.backupObjectRef;
            v.spec.bootGroup = jv.bootGroup;
            v.spec.noAgent = jv.noAgent;
            v.spec.testIp = jv.testIp;
            v.spec.hwProfile.putAll(JobSpecs.hwProfile(jv));
            v.checks = JobSpecs.checks(jv);
            c.vms.add(v);
        }
        store.saveRun(c.run);
    }

    private Result runPhases(Ctx c) {
        if (c.run.dryRun) {
            history.record("run", c.run.uuid, "DRY_RUN", "dry run: nothing restored", null);
            c.notes.add("dry run: nothing restored");
            checkpoint(c);
            return Result.NOT_VERIFIED;
        }
        if (c.target == null) {
            throw new IllegalStateException("The lab has no target");
        }
        // PREPARING
        setPhase(c, Phase.PREPARING);
        c.lease = services.network().lease(c.ref);
        long leaseRow = resourceLog.intend(c.ref, ResourceKind.VLAN_LEASE, "run:" + c.run.id);
        store.setResourceState(leaseRow, "created", "vlan " + c.lease.vlan);
        c.run.vlan = c.lease.vlan;
        store.saveRun(c.run);
        c.verifier = services.verifier().create(c.ref, c.lease);
        c.run.verifierRef = StringUtils.abbreviate(c.verifier.id, 120);
        store.saveRun(c.run);
        history.record("run", c.run.uuid, "PREPARED", "Lab VLAN " + c.lease.vlan + " leased, verifier ready", null);

        // RESTORING
        setPhase(c, Phase.RESTORING);
        restoreAll(c);

        // ISOLATING
        setPhase(c, Phase.ISOLATING);
        for (VmCtx v : c.vms) {
            if (!VmState.RESTORED.name().equals(v.row.state)) {
                continue;
            }
            try {
                v.lab = v.driver.vm(v.handle);
                v.row.labVmid = v.lab.vmid;
                v.row.labNode = v.lab.node;
                services.network().attach(v.lab, c.lease);
                services.network().verifyIsolated(v.lab, c.lease);
                setVm(v, VmState.ISOLATED, null);
            } catch (RuntimeException e) {
                v.hardFail = true;
                setVm(v, VmState.UNHEALTHY, "Not powered on: lab isolation could not be verified: " + e.getMessage());
            }
        }

        // BOOT_GROUP
        setPhase(c, Phase.BOOT_GROUP);
        bootGroups(c);

        // EVIDENCE
        setPhase(c, Phase.EVIDENCE);
        evidence(c);

        List<VmOutcome> outcomes = new ArrayList<>();
        for (VmCtx v : c.vms) {
            outcomes.add(new VmOutcome(v.job.required, VmState.valueOf(v.row.state), !v.warnings.isEmpty()));
        }
        return StatusRules.result(outcomes, false, false);
    }

    // ---------------------------------------------------------------- restoring

    private void restoreAll(Ctx c) {
        SourceKind sk = c.sourceRef.kind;
        List<VmCtx> pending = new ArrayList<>();
        for (VmCtx v : c.vms) {
            v.driver = services.driverFor(sk, c.target.kind, platformOf(v.job));
            if (v.driver == null) {
                setVm(v, VmState.UNHEALTHY, "No restore driver supports " + sk + " to " + c.target.kind);
                continue;
            }
            RestorePointRef rp = v.driver.resolve(c.sourceRef, v.spec, policy(c));
            if (rp == null) {
                setVm(v, VmState.UNHEALTHY, "No restore point");
                continue;
            }
            v.row.rpId = rp.id;
            v.row.rpTime = rp.time;
            long ageSec = rp.time == null ? 0 : Duration.between(rp.time, clock.instant()).getSeconds();
            v.row.rpoAgeSec = ageSec;
            if (rp.time != null && ageSec > c.job.maxRpAgeHours * 3600L) {
                setVm(v, VmState.UNHEALTHY, "Failed (stale backup): the latest restore point is " + ageSec / 3600 + " h old, the limit is "
                        + c.job.maxRpAgeHours + " h");
                continue;
            }
            store.saveRunVm(v.row);
            pending.add(v);
        }
        int limit = Math.max(1, c.sourceRef.maxConcurrentRestores);
        Map<VmCtx, Instant> active = new LinkedHashMap<>();
        while (!pending.isEmpty() || !active.isEmpty()) {
            checkpoint(c);
            while (!pending.isEmpty() && active.size() < limit) {
                VmCtx v = pending.remove(0);
                try {
                    RestoreRequest rq = new RestoreRequest();
                    rq.run = c.ref;
                    rq.source = c.sourceRef;
                    rq.target = c.target;
                    rq.vm = v.spec;
                    rq.point = new RestorePointRef(v.row.rpId, v.row.rpTime, v.spec.backupObjectRef);
                    rq.labVmName = labName(c, v);
                    rq.log = resourceLog;
                    setVm(v, VmState.RESTORING, null);
                    v.handle = v.driver.start(rq);
                    v.row.restoreSessionId = StringUtils.abbreviate(v.handle.sessionId, 120);
                    store.saveRunVm(v.row);
                    active.put(v, clock.instant());
                } catch (RuntimeException e) {
                    setVm(v, VmState.UNHEALTHY, "Restore could not start: " + e.getMessage());
                }
            }
            List<VmCtx> done = new ArrayList<>();
            for (VmCtx v : active.keySet()) {
                RestoreStatus st;
                try {
                    st = v.driver.poll(v.handle);
                } catch (RuntimeException e) {
                    st = new RestoreStatus(RestoreStatus.State.FAILED, e.getMessage());
                }
                if (st.state == RestoreStatus.State.RUNNING) {
                    continue;
                }
                done.add(v);
                if (st.state == RestoreStatus.State.COMPLETED) {
                    setVm(v, VmState.RESTORED, null);
                } else {
                    setVm(v, VmState.UNHEALTHY, "Restore " + (st.state == RestoreStatus.State.TIMED_OUT ? "timed out" : "failed") + ": " + st.message);
                }
            }
            for (VmCtx v : done) {
                active.remove(v);
            }
            if (!active.isEmpty() || !pending.isEmpty()) {
                pause();
            }
        }
    }

    private String policy(Ctx c) {
        return StringUtils.isNotBlank(c.run.policy) ? c.run.policy : c.job.restorePointPolicy;
    }

    /** {@code rl-<run#>-<vm>}, at most 40 characters (the Veeam job-name limit). */
    static String labName(Ctx c, VmCtx v) {
        String base = "rl-" + c.run.id + "-" + v.job.name.replaceAll("[^A-Za-z0-9-]", "-");
        return base.length() > 40 ? base.substring(0, 40) : base;
    }

    // ---------------------------------------------------------------- boot groups and checks

    private void bootGroups(Ctx c) {
        TreeSet<Integer> groups = new TreeSet<>();
        for (VmCtx v : c.vms) {
            groups.add(v.job.bootGroup);
        }
        boolean stopDependents = !"continue".equalsIgnoreCase(c.job.failurePolicy);
        for (int g : groups) {
            checkpoint(c);
            List<VmCtx> members = new ArrayList<>();
            for (VmCtx v : c.vms) {
                if (v.job.bootGroup == g) {
                    members.add(v);
                }
            }
            if (stopDependents && !earlierRequiredHealthy(c, g)) {
                for (VmCtx v : members) {
                    if (VmState.ISOLATED.name().equals(v.row.state) || VmState.PENDING.name().equals(v.row.state)) {
                        setVm(v, VmState.SKIPPED, "Skipped: a required VM of an earlier boot group is not healthy");
                    }
                }
                continue;
            }
            List<VmCtx> booting = new ArrayList<>();
            for (VmCtx v : members) {
                if (!VmState.ISOLATED.name().equals(v.row.state)) {
                    continue;
                }
                try {
                    v.driver.powerOn(v.handle);
                    v.bootStart = clock.instant();
                    setVm(v, VmState.BOOTING, null);
                    booting.add(v);
                } catch (RuntimeException e) {
                    setVm(v, VmState.UNHEALTHY, "Power on failed: " + e.getMessage());
                }
            }
            while (!booting.isEmpty()) {
                checkpoint(c);
                List<VmCtx> resolved = new ArrayList<>();
                for (VmCtx v : booting) {
                    if (evaluate(c, v)) {
                        resolved.add(v);
                    }
                }
                booting.removeAll(resolved);
                if (!booting.isEmpty()) {
                    pause();
                }
            }
        }
    }

    private boolean earlierRequiredHealthy(Ctx c, int group) {
        for (VmCtx v : c.vms) {
            if (v.job.bootGroup < group && v.job.required && !VmState.HEALTHY.name().equals(v.row.state)) {
                return false;
            }
        }
        return true;
    }

    /** Runs the VM's checks once. Returns true when the VM is resolved (healthy or timed out). */
    private boolean evaluate(Ctx c, VmCtx v) {
        boolean allRequired = true;
        for (int i = 0; i < v.checks.size(); i++) {
            CheckSpec spec = v.checks.get(i);
            CheckResult prev = v.last.get(i);
            if (prev != null && prev.passed) {
                continue;
            }
            CheckResult res = runCheck(c, v, spec);
            v.last.put(i, res);
            if (spec.required && !res.passed) {
                allRequired = false;
            }
        }
        int timeoutMin = v.job.bootTimeoutMin != null ? v.job.bootTimeoutMin : settings.current().bootTimeoutMinutes;
        long elapsed = Duration.between(v.bootStart, clock.instant()).getSeconds();
        if (allRequired) {
            v.row.bootSeconds = (int) elapsed;
            for (int i = 0; i < v.checks.size(); i++) {
                CheckResult r = v.last.get(i);
                if (!v.checks.get(i).required && r != null && !r.passed) {
                    v.warnings.add("Optional check " + v.checks.get(i).type + " failed: " + r.detail);
                }
            }
            setVm(v, VmState.HEALTHY, null);
            screenshot(c, v);
            return true;
        }
        if (elapsed >= timeoutMin * 60L) {
            v.row.bootSeconds = (int) elapsed;
            StringBuilder why = new StringBuilder("Checks did not pass within " + timeoutMin + " min:");
            for (int i = 0; i < v.checks.size(); i++) {
                CheckResult r = v.last.get(i);
                if (v.checks.get(i).required && (r == null || !r.passed)) {
                    why.append(' ').append(v.checks.get(i).type).append(" (").append(r == null ? "not run" : r.detail).append(");");
                }
            }
            setVm(v, VmState.TIMED_OUT, why.toString());
            screenshot(c, v);
            return true;
        }
        return false;
    }

    private CheckResult runCheck(Ctx c, VmCtx v, CheckSpec spec) {
        long t0 = clock.millis();
        CheckResult r;
        try {
            if ("heartbeat".equals(spec.type)) {
                r = v.job.noAgent ? CheckResult.skip("no guest agent expected") : v.driver.heartbeat(v.handle)
                        ? CheckResult.pass("agent answered") : CheckResult.fail("agent did not answer");
            } else {
                r = services.verifier().run(c.verifier, spec);
            }
        } catch (RuntimeException e) {
            r = CheckResult.fail("check could not run: " + e.getMessage());
        }
        r.millis = clock.millis() - t0;
        return r;
    }

    private void screenshot(Ctx c, VmCtx v) {
        if (!JobSpecs.wantsScreenshot(v.job) || v.lab == null) {
            return;
        }
        try {
            Artefact a = services.collector().screenshot(v.lab);
            a.name = StringUtils.defaultIfBlank(a.name, "screenshot.png");
            a.meta.put("vm_state", v.row.state);
            StoredRef ref = services.store().put(c.ref, v.row.name, a.sha256 == null ? a.withHash() : a);
            c.stored.add(ref);
            v.row.screenshotEvidenceId = ref.id;
            store.saveRunVm(v.row);
        } catch (RuntimeException e) {
            v.warnings.add("Screenshot unavailable: " + e.getMessage());
            saveWarnings(v);
        }
    }

    // ---------------------------------------------------------------- evidence

    private void evidence(Ctx c) {
        for (VmCtx v : c.vms) {
            persistChecks(v);
            List<FileSpec> files = JobSpecs.files(v.job);
            if (files.isEmpty() || !VmState.HEALTHY.name().equals(v.row.state)) {
                saveWarnings(v);
                continue;
            }
            checkpoint(c);
            List<Artefact> got;
            try {
                got = services.collector().extract(v.lab, files);
            } catch (RuntimeException e) {
                v.warnings.add("File proof unavailable: " + e.getMessage());
                saveWarnings(v);
                continue;
            }
            for (int i = 0; i < files.size() && i < got.size(); i++) {
                FileSpec spec = files.get(i);
                Artefact a = got.get(i);
                if (a.unavailable()) {
                    v.warnings.add("Boot verified, file proof unavailable (" + a.meta.get("unavailable") + "): " + spec.path);
                    continue;
                }
                String bad = FileExpect.check(spec, a);
                try {
                    StoredRef ref = services.store().put(c.ref, v.row.name, a.sha256 == null ? a.withHash() : a);
                    c.stored.add(ref);
                    v.evidenceIds.add(ref.id);
                } catch (RuntimeException e) {
                    v.warnings.add("File proof not stored: " + e.getMessage());
                }
                if (bad != null) {
                    v.hardFail = true;
                    setVm(v, VmState.UNHEALTHY, "File proof failed: " + bad);
                }
            }
            v.row.fileEvidenceIds = String.join(",", v.evidenceIds);
            saveWarnings(v);
        }
        writeManifest(c);
    }

    private void writeManifest(Ctx c) {
        if (c.stored.isEmpty()) {
            return;
        }
        try {
            ObjectNode root = MAPPER.createObjectNode();
            root.put("run", c.run.uuid);
            ArrayNode arr = root.putArray("artefacts");
            for (StoredRef s : c.stored) {
                ObjectNode o = arr.addObject();
                o.put("key", s.key);
                o.put("sha256", s.sha256);
                o.put("size", s.size);
                o.put("captured", s.captured == null ? null : s.captured.toString());
            }
            Artefact m = new Artefact();
            m.name = "manifest.json";
            m.contentType = "application/json";
            m.data = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
            m.withHash();
            services.store().put(c.ref, null, m);
            c.run.manifestSha256 = m.sha256;
            store.saveRun(c.run);
        } catch (Exception e) {
            c.notes.add("Evidence manifest not stored: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- teardown

    private boolean teardown(Ctx c) {
        for (VmCtx v : c.vms) {
            if (v.handle != null) {
                try {
                    v.driver.teardown(v.handle);
                } catch (RuntimeException e) {
                    LOG.warn("Teardown of VM {} in run {}: {}", v.row.name, c.run.uuid, e.getMessage());
                }
            }
        }
        if (c.verifier != null) {
            try {
                services.verifier().destroy(c.verifier);
            } catch (RuntimeException e) {
                LOG.warn("Verifier teardown in run {}: {}", c.run.uuid, e.getMessage());
            }
        }
        return teardownRows(c);
    }

    /** The reverse walk of {@code rl_resource}. @return true when everything including the VLAN lease is released */
    private boolean teardownRows(Ctx c) {
        List<ResourceRow> left = reaping.reapAllButLease(c.run.id);
        Integer vlan = c.run.vlan;
        if (left.isEmpty()) {
            try {
                reaping.releaseLease(c.run.id, vlan);
                history.record("run", c.run.uuid, "TEARDOWN", "Teardown complete" + (vlan == null ? "" : ", VLAN " + vlan + " released"), null);
                return true;
            } catch (RuntimeException e) {
                reaping.quarantineLease(c.run.id, vlan, "release failed: " + e.getMessage());
                history.record("run", c.run.uuid, "TEARDOWN_INCOMPLETE", "The lab VLAN could not be released: " + e.getMessage(), null);
                return false;
            }
        }
        StringBuilder sb = new StringBuilder("Teardown incomplete, VLAN quarantined. Left: ");
        for (ResourceRow r : left) {
            sb.append(r.kind).append(' ').append(r.extRef).append("; ");
        }
        reaping.quarantineLease(c.run.id, vlan, "teardown incomplete");
        history.record("run", c.run.uuid, "TEARDOWN_INCOMPLETE", sb.toString(), null);
        return false;
    }

    // ---------------------------------------------------------------- finish

    private void finish(Ctx c, Result result, String message, boolean teardownComplete) {
        Run r = store.findRun(c.run.id);
        if (r == null) {
            return;
        }
        r.manifestSha256 = c.run.manifestSha256 != null ? c.run.manifestSha256 : r.manifestSha256;
        r.phase = Phase.REPORTING.name();
        store.saveRun(r);
        String text = message;
        if (text == null && !c.notes.isEmpty()) {
            text = String.join("; ", c.notes);
        }
        r.result = result.label();
        r.message = StringUtils.abbreviate(Redact.safe(text), 1000);
        r.teardownIncomplete = !teardownComplete;
        RunRef ref = ref(r);
        for (RunListener l : services.listeners()) {
            try {
                l.finished(ref, result.label(), teardownComplete);
            } catch (RuntimeException e) {
                LOG.warn("Run listener {} failed for run {}: {}", l.getClass().getSimpleName(), r.uuid, e.getMessage());
            }
        }
        r.phase = Phase.DONE.name();
        r.ended = clock.instant();
        r.leaseUntil = null;
        r.queueReason = null;
        r.status = StatusRules.status(Phase.DONE, result, r.teardownIncomplete, r.released, false).label();
        store.saveRun(r);
        history.record("run", r.uuid, "DONE", "Run finished: " + result.label() + " (" + r.status + ")"
                + (r.message == null ? "" : ". " + r.message), null);
        raiseAlerts(c, r, result, teardownComplete);
    }

    private void raiseAlerts(Ctx c, Run r, Result result, boolean teardownComplete) {
        try {
            if (!teardownComplete) {
                alerts.raise("Recovery Labs: teardown incomplete for run " + r.uuid, "A leftover of the run is still present and its lab VLAN is quarantined. "
                        + "Open Recovery Labs, Orphans & Capacity, and clear it. Run " + r.uuid + ".");
            }
            if (r.dryRun || c.job == null) {
                return;
            }
            String key = "job:" + c.job.uuid;
            String subject = "Recovery Labs: " + c.job.name + " " + result.label();
            if (result == Result.NOT_VERIFIED || result == Result.ERROR) {
                alerts.raiseOnTransition(key, RlAlerts.State.FAULT, subject, "Run " + r.uuid + " of job " + c.job.name + " ended " + result.label()
                        + (r.message == null ? "" : ": " + r.message));
            } else if (result == Result.VERIFIED || result == Result.WARNINGS) {
                alerts.raiseOnTransition(key, RlAlerts.State.OK, subject, "Run " + r.uuid + " of job " + c.job.name + " is verified again.");
            }
        } catch (RuntimeException e) {
            LOG.warn("Alerting for run {} failed: {}", r.uuid, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- helpers

    private void setPhase(Ctx c, Phase p) {
        c.run.phase = p.name();
        c.run.status = StatusRules.status(p, null, false, false, false).label();
        Run fresh = store.findRun(c.run.id);
        if (fresh != null) {
            fresh.phase = c.run.phase;
            fresh.status = c.run.status;
            fresh.started = c.run.started != null ? c.run.started : fresh.started;
            fresh.vlan = c.run.vlan != null ? c.run.vlan : fresh.vlan;
            fresh.verifierRef = c.run.verifierRef != null ? c.run.verifierRef : fresh.verifierRef;
            store.saveRun(fresh);
        }
        history.record("run", c.run.uuid, "PHASE", p.name(), null);
    }

    /** Between steps: honours a cancel request and the deadline. Not called during teardown. */
    private void checkpoint(Ctx c) {
        Run fresh = store.findRun(c.run.id);
        if (fresh != null && fresh.cancelRequested) {
            throw new CancelledException();
        }
        if (fresh != null && fresh.deadline != null && clock.instant().isAfter(fresh.deadline)) {
            throw new DeadlineException();
        }
    }

    private void setVm(VmCtx v, VmState s, String error) {
        v.row.state = s.name();
        if (error != null) {
            v.row.error = StringUtils.abbreviate(Redact.safe(error), 1000);
        }
        persistChecks(v);
        store.saveRunVm(v.row);
        history.record("run_vm", v.row.uuid, "STATE", s.name() + (error == null ? "" : ": " + error), null);
    }

    private void saveWarnings(VmCtx v) {
        v.row.warnings = v.warnings.isEmpty() ? null : StringUtils.abbreviate(String.join("; ", v.warnings), 4000);
        store.saveRunVm(v.row);
    }

    private void persistChecks(VmCtx v) {
        if (v.last.isEmpty()) {
            return;
        }
        ArrayNode arr = MAPPER.createArrayNode();
        for (int i = 0; i < v.checks.size(); i++) {
            CheckResult r = v.last.get(i);
            ObjectNode o = arr.addObject();
            o.put("type", v.checks.get(i).type);
            o.put("required", v.checks.get(i).required);
            o.put("ran", r != null);
            if (r != null) {
                o.put("passed", r.passed);
                o.put("skipped", r.skipped);
                o.put("detail", StringUtils.abbreviate(Redact.safe(r.detail), 300));
                o.put("millis", r.millis);
            }
        }
        v.row.checksJson = arr.toString();
    }

    private void pause() {
        long ms = settings.current().pollMillis;
        if (ms <= 0) {
            return;
        }
        try {
            sleeper.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancelledException();
        }
    }
}
