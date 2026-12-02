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
package org.apache.cloudstack.recoverylabs;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.core.HistoryServiceImpl;
import org.apache.cloudstack.recoverylabs.core.RlAlertsImpl;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.engine.EngineSettings;
import org.apache.cloudstack.recoverylabs.engine.OrphanService;
import org.apache.cloudstack.recoverylabs.engine.ResourceLogImpl;
import org.apache.cloudstack.recoverylabs.engine.RunControlImpl;
import org.apache.cloudstack.recoverylabs.engine.RunEngine;
import org.apache.cloudstack.recoverylabs.spi.EvidenceCollector;
import org.apache.cloudstack.recoverylabs.spi.EvidenceStore;
import org.apache.cloudstack.recoverylabs.spi.LabNetwork;
import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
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
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.Verifier;

/** A run engine over an in-memory store and scripted fakes of every lane interface: what a lane would do, without Veeam, Proxmox or a database. */
public class Harness {

    /** A clock the test moves; the engine's sleeper advances it, so a 15 minute boot timeout takes no real time. */
    public static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-02T01:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        public void advance(Duration d) {
            now = now.plus(d);
        }
    }

    public final MemRlStore store = new MemRlStore();
    public final MutableClock clock = new MutableClock();
    public final EngineSettings settings = new EngineSettings() {
        @Override
        public EngineSettings current() {
            return this;
        }
    };
    public final FakeDriver driver = new FakeDriver();
    public final FakeNetwork network = new FakeNetwork();
    public final FakeVerifier verifier = new FakeVerifier();
    public final FakeCollector collector = new FakeCollector();
    public final FakeEvidence evidence = new FakeEvidence();
    public final FakeReaper reaper = new FakeReaper();
    public final List<String> alertsSent = new ArrayList<>();
    public final List<String> finished = new ArrayList<>();
    public final List<Runnable> queuedTasks = new ArrayList<>();
    public final RlServices services;
    public final ResourceLogImpl log = new ResourceLogImpl(store);
    public final HistoryServiceImpl history = new HistoryServiceImpl(store);
    public final RlAlertsImpl alerts = new RlAlertsImpl(store, (title, body) -> alertsSent.add(title));
    public RunEngine engine;
    public RunControlImpl control;
    public OrphanService orphans;
    public boolean deferExecution;
    public Job job;
    public Lab lab;
    public Source source;

    public Harness() {
        settings.mode = "live";
        settings.pollMillis = 15000;
        settings.runMaxMinutes = 240;
        settings.bootTimeoutMinutes = 15;
        driver.log = log;
        network.calls = driver.calls;
        TargetCatalog catalog = new TargetCatalog() {
            @Override
            public TargetRef find(long id) {
                TargetRef t = new TargetRef();
                t.id = id;
                t.name = "p3-lab";
                t.kind = TargetKind.PROXMOX;
                t.maxConcurrentRuns = 2;
                return t;
            }

            @Override
            public List<TargetRef> list() {
                return Collections.singletonList(find(1));
            }

            @Override
            public TargetCapacity capacity(TargetRef target) {
                return null;
            }
        };
        services = new RlServices().withDrivers(Collections.singletonList(driver)).withNetwork(network).withVerifier(verifier).withCollector(collector)
                .withStore(evidence).withCatalog(catalog).withReapers(Collections.singletonList(reaper))
                .withListeners(Collections.singletonList((run, result, ok) -> finished.add(result + (ok ? "" : " (teardown incomplete)"))));
        build();
    }

    public void build() {
        engine = new RunEngine(store, services, settings, history, alerts, log, clock, 7L, s -> s, r -> {
            if (deferExecution) {
                queuedTasks.add(r);
            } else {
                r.run();
            }
        });
        engine.setSleeper(ms -> clock.advance(Duration.ofMillis(ms)));
        control = new RunControlImpl(store, history, settings, clock);
        orphans = new OrphanService(store, services, engine.reaping(), settings, history, alerts, clock);
    }

    /** A source, a lab, and a job with the given VMs. {@code vms} entries are {name, group, required, checksJson}. */
    public Job seed(String failurePolicy, String[]... vms) {
        source = new Source();
        source.name = "p2-vbr01";
        source.url = "https://vbr";
        source.username = "svc";
        source.passwordEnc = "secret";
        source.maxConcurrentRestores = 2;
        store.insertSource(source);
        lab = new Lab();
        lab.name = "lab-a";
        lab.targetId = 1L;
        store.insertLab(lab);
        job = new Job();
        job.name = "Customer A weekly";
        job.domainId = 5;
        job.haloClientId = 42L;
        job.sourceId = source.id;
        job.labId = lab.id;
        job.failurePolicy = failurePolicy;
        store.insertJob(job);
        List<JobVm> list = new ArrayList<>();
        for (String[] v : vms) {
            JobVm jv = new JobVm();
            jv.name = v[0];
            jv.backupObjectRef = "obj-" + v[0];
            jv.bootGroup = Integer.parseInt(v[1]);
            jv.required = Boolean.parseBoolean(v[2]);
            jv.checks = v.length > 3 ? v[3] : null;
            jv.evidence = v.length > 4 ? v[4] : null;
            list.add(jv);
        }
        store.replaceJobVms(job.id, list);
        return job;
    }

    public Run enqueue() {
        RunRef ref = control.enqueue(job.id, org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger.MANUAL, 1L, false, null);
        return store.findRun(ref.id);
    }

    /** Queue and run to the end on the calling thread. */
    public Run runToEnd() {
        Run r = enqueue();
        engine.tick();
        return store.findRun(r.id);
    }

    public Run run(long id) {
        return store.findRun(id);
    }

    public boolean alertSent(String fragment) {
        return alertsSent.stream().anyMatch(a -> a.contains(fragment));
    }

    // ================================================================ fakes

    public static class FakeDriver implements RestoreDriver {
        public org.apache.cloudstack.recoverylabs.spi.ResourceLog log;
        public Instant rpTime = Instant.parse("2026-12-02T00:00:00Z");
        public boolean noRestorePoint;
        public int pollsRunning;
        public String failRestoreOf;
        public boolean failTeardown;
        public Map<String, Boolean> agent = new HashMap<>();
        public Runnable onPoll;
        public List<String> calls = new ArrayList<>();
        private final Map<String, Long> rows = new HashMap<>();
        private final Map<String, Integer> polls = new HashMap<>();

        @Override
        public String key() {
            return "fake";
        }

        @Override
        public boolean supports(SourceKind s, TargetKind t, BackupPlatform p) {
            return true;
        }

        @Override
        public Readiness ready(SourceRef s, TargetRef t) {
            return Readiness.ok();
        }

        @Override
        public RestorePointRef resolve(SourceRef s, VmSpec vm, String policy) {
            return noRestorePoint ? null : new RestorePointRef("rp-" + vm.name, rpTime, vm.backupObjectRef);
        }

        @Override
        public RestoreHandle start(RestoreRequest r) {
            calls.add("start " + r.vm.name);
            long row = log.intend(r.run, ResourceKind.PVE_VM, r.labVmName);
            log.created(row);
            rows.put(r.vm.name, row);
            RestoreHandle h = new RestoreHandle();
            h.driverKey = "fake";
            h.sessionId = "sess-" + r.vm.name;
            h.vmRef = r.vm.name;
            return h;
        }

        @Override
        public RestoreStatus poll(RestoreHandle h) {
            if (onPoll != null) {
                onPoll.run();
            }
            if (h.vmRef.equals(failRestoreOf)) {
                return new RestoreStatus(RestoreStatus.State.FAILED, "disk read error");
            }
            int n = polls.merge(h.vmRef, 1, Integer::sum);
            return n > pollsRunning ? new RestoreStatus(RestoreStatus.State.COMPLETED, "") : new RestoreStatus(RestoreStatus.State.RUNNING, "");
        }

        @Override
        public void powerOn(RestoreHandle h) {
            calls.add("powerOn " + h.vmRef);
        }

        @Override
        public boolean heartbeat(RestoreHandle h) {
            return agent.getOrDefault(h.vmRef, true);
        }

        @Override
        public void teardown(RestoreHandle h) {
            calls.add("teardown " + h.vmRef);
            if (failTeardown) {
                throw new IllegalStateException("PVE refused the delete");
            }
            Long row = rows.get(h.vmRef);
            if (row != null) {
                log.deleted(row);
            }
        }

        @Override
        public LabVmRef vm(RestoreHandle h) {
            LabVmRef v = new LabVmRef();
            v.node = "p3-hv03";
            v.vmid = "990" + Math.abs(h.vmRef.hashCode() % 900);
            v.name = h.vmRef;
            return v;
        }
    }

    public static class FakeNetwork implements LabNetwork {
        public int nextVlan = 1100;
        public String failVerifyFor;
        public List<String> calls = new ArrayList<>();

        @Override
        public VlanLease lease(RunRef run) {
            calls.add("lease");
            return new VlanLease(nextVlan++, run.id);
        }

        @Override
        public void attach(LabVmRef vm, VlanLease lease) {
            calls.add("attach " + vm.name);
        }

        @Override
        public void verifyIsolated(LabVmRef vm, VlanLease lease) {
            calls.add("verify " + vm.name);
            if (vm.name.equals(failVerifyFor)) {
                throw new IllegalStateException("net0 has no lab tag");
            }
        }

        @Override
        public void release(VlanLease lease) {
            calls.add("release " + lease.vlan);
        }

        @Override
        public void quarantine(VlanLease lease, String reason) {
            calls.add("quarantine " + lease.vlan);
        }
    }

    public static class FakeVerifier implements Verifier {
        /** check type to pass or fail; absent means pass. */
        public final Map<String, Boolean> results = new HashMap<>();
        public final List<String> ran = new ArrayList<>();
        public boolean destroyed;

        @Override
        public VerifierRef create(RunRef run, VlanLease lease) {
            VerifierRef v = new VerifierRef();
            v.id = "rl-verifier-" + run.id;
            return v;
        }

        @Override
        public CheckResult run(VerifierRef v, CheckSpec c) {
            ran.add(c.type + "@" + c.vmName);
            return results.getOrDefault(c.type, true) ? CheckResult.pass("ok") : CheckResult.fail(c.type + " refused");
        }

        @Override
        public void destroy(VerifierRef v) {
            destroyed = true;
        }
    }

    public static class FakeCollector implements EvidenceCollector {
        public boolean screenshotFails;
        public final List<String> shots = new ArrayList<>();
        public Map<String, String> unavailable = new HashMap<>();
        public Map<String, String> contents = new HashMap<>();

        @Override
        public Artefact screenshot(LabVmRef vm) {
            if (screenshotFails) {
                throw new IllegalStateException("VNC refused");
            }
            shots.add(vm.name);
            Artefact a = new Artefact();
            a.name = "screenshot.png";
            a.data = ("png-" + vm.name).getBytes();
            return a.withHash();
        }

        @Override
        public List<Artefact> extract(LabVmRef vm, List<FileSpec> files) {
            List<Artefact> out = new ArrayList<>();
            for (FileSpec f : files) {
                Artefact a = new Artefact();
                a.name = f.path.replaceAll("[^A-Za-z0-9.]", "_");
                if (unavailable.containsKey(f.path)) {
                    a.meta.put("unavailable", unavailable.get(f.path));
                } else {
                    a.data = contents.getOrDefault(f.path, "hello restored").getBytes();
                    a.meta.put("size", String.valueOf(a.data.length));
                    a.withHash();
                    a.meta.put("sha256", a.sha256);
                }
                out.add(a);
            }
            return out;
        }
    }

    public static class FakeEvidence implements EvidenceStore {
        public final List<String> keys = new ArrayList<>();
        public boolean failPut;

        @Override
        public StoredRef put(RunRef run, String vmName, Artefact a) {
            if (failPut) {
                throw new IllegalStateException("RGW unreachable");
            }
            StoredRef r = new StoredRef();
            r.id = "ev-" + (keys.size() + 1);
            r.key = "runs/" + run.domainId + "/" + run.uuid + "/" + (vmName == null ? "" : vmName + "/") + a.name;
            r.sha256 = a.sha256;
            r.size = a.data.length;
            r.captured = a.captured;
            keys.add(r.key);
            return r;
        }

        @Override
        public StoredRef putReport(long domainId, String name, Artefact a) {
            StoredRef r = new StoredRef();
            r.id = "rep-" + (keys.size() + 1);
            r.key = "reports/" + domainId + "/" + name;
            keys.add(r.key);
            return r;
        }

        @Override
        public URI downloadUrl(StoredRef ref, Duration ttl) {
            return URI.create("https://rgw/" + ref.key);
        }

        @Override
        public void purge(StoredRef ref) {
            keys.remove(ref.key);
        }
    }

    public static class FakeReaper implements ResourceReaper {
        public boolean succeed = true;
        public final Set<String> deleted = new HashSet<>();

        @Override
        public boolean handles(ResourceKind kind) {
            return kind != ResourceKind.VLAN_LEASE;
        }

        @Override
        public boolean delete(ResourceRow row) {
            if (succeed) {
                deleted.add(row.extRef);
            }
            return succeed;
        }
    }

    public static String[] vm(String name, int group, boolean required, String... more) {
        List<String> l = new ArrayList<>(Arrays.asList(name, String.valueOf(group), String.valueOf(required)));
        l.addAll(Arrays.asList(more));
        return l.toArray(new String[0]);
    }
}
