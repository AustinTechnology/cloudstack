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
package org.apache.cloudstack.recoverylabs.reports;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.apache.cloudstack.recoverylabs.MemRlStore;
import org.apache.cloudstack.recoverylabs.core.HistoryServiceImpl;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Artefact;
import org.apache.cloudstack.recoverylabs.spi.EvidenceStore;
import org.apache.cloudstack.recoverylabs.spi.RlValues;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;

/** Scripted fakes for the reports lane: the run tables in memory, a recording Halo, a recording evidence store. No real Halo, no real bucket, no credential. */
public class Fixture {
    public static final long DOMAIN = 7;
    public static final long HALO_CLIENT = 42;

    /** A clock a test moves. */
    public static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-15T01:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void set(String iso) {
            now = Instant.parse(iso);
        }
    }

    public static class FakeHalo implements HaloGateway {
        Mode mode = Mode.DRYRUN;
        String unavailable;
        RuntimeException failure;
        final List<TicketIntent> intents = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final List<Boolean> publicNotes = new ArrayList<>();
        long nextTicket = 9001;

        @Override
        public Mode effectiveMode() {
            return mode;
        }

        @Override
        public String unavailable() {
            return unavailable;
        }

        @Override
        public TicketRef openOrCorrelate(TicketIntent intent) {
            if (failure != null) {
                throw failure;
            }
            intents.add(intent);
            return new TicketRef(intents.size(), nextTicket);
        }

        @Override
        public void addNote(TicketRef ref, String note) {
            if (failure != null) {
                throw failure;
            }
            notes.add(note);
        }
    }

    public static class FakeEvidenceStore implements EvidenceStore {
        final List<String> names = new ArrayList<>();
        final List<RlValues.Artefact> reports = new ArrayList<>();
        final List<String> purged = new ArrayList<>();
        RuntimeException putFailure;
        boolean publicEndpoint = true;

        @Override
        public StoredRef put(RunRef run, String vmName, RlValues.Artefact artefact) {
            throw new UnsupportedOperationException("the reports lane never writes run evidence");
        }

        @Override
        public StoredRef putReport(long domainId, String name, RlValues.Artefact artefact) {
            if (putFailure != null) {
                throw putFailure;
            }
            names.add(name);
            reports.add(artefact);
            StoredRef r = new StoredRef();
            r.id = "ev-" + names.size();
            r.key = "reports/dom-" + domainId + "/" + name;
            r.sha256 = artefact.sha256;
            r.size = artefact.data.length;
            return r;
        }

        @Override
        public URI downloadUrl(StoredRef ref, Duration ttl) {
            return publicEndpoint ? URI.create("https://rgw.example.test/" + ref.key + "?ttl=" + ttl.getSeconds()) : null;
        }

        @Override
        public void purge(StoredRef ref) {
            purged.add(ref.key);
        }
    }

    public static class FakeIndex implements EvidenceIndex {
        final Map<String, Artefact> items = new HashMap<>();
        final Map<String, String> workers = new HashMap<>();

        Artefact add(String id, String key, String sha, long size, String method, String path) {
            Artefact a = new Artefact();
            a.id = id;
            a.found = true;
            a.key = key;
            a.name = key.substring(key.lastIndexOf('/') + 1);
            a.sha256 = sha;
            a.size = size;
            a.method = method;
            a.path = path;
            items.put(id, a);
            return a;
        }

        @Override
        public Artefact find(String id) {
            Artefact a = items.get(id);
            if (a != null) {
                return a;
            }
            Artefact n = new Artefact();
            n.id = id;
            return n;
        }

        @Override
        public String workerPyz(String worker) {
            return workers.get(worker);
        }
    }

    public static class FakeNames implements Names {
        final Map<Long, String> halo = new HashMap<>();
        final Map<Long, String> domains = new HashMap<>();

        @Override
        public String haloClient(Long id) {
            return id == null ? null : halo.get(id);
        }

        @Override
        public String domain(long id) {
            return domains.get(id);
        }
    }

    public final MemRlStore rl = new MemRlStore();
    public final MemReportStore store = new MemReportStore();
    public final FakeHalo halo = new FakeHalo();
    public final FakeEvidenceStore evidence = new FakeEvidenceStore();
    public final FakeIndex index = new FakeIndex();
    public final FakeNames names = new FakeNames();
    public final MutableClock clock = new MutableClock();
    public final List<String> historyLines = new ArrayList<>();
    public boolean evidenceInstalled = true;
    public int retentionDays = 400;
    public final ReportBuilder builder;
    public final ReportEngine engine;
    public Job job;
    public Lab lab;

    public Fixture() {
        names.halo.put(HALO_CLIENT, "Acme Pty Ltd");
        names.domains.put(DOMAIN, "ACME");
        index.workers.put("rl-worker-p3", "9f".repeat(32));
        builder = new ReportBuilder(rl, names, index);
        HistoryServiceImpl history = new HistoryServiceImpl(rl);
        engine = new ReportEngine(store, rl, builder, () -> evidenceInstalled ? evidence : null, halo, new org.apache.cloudstack.recoverylabs.spi.HistoryService() {
            @Override
            public void record(String type, String uuid, String event, String description, Long userId) {
                historyLines.add(type + " " + event + ": " + description);
                history.record(type, uuid, event, description, userId);
            }
        }, clock, () -> retentionDays);
        lab = new Lab();
        lab.name = "lab-p3";
        rl.insertLab(lab);
        job = job("nightly", "on_failure", "dc01", "sql01");
    }

    public Job job(String name, String haloNotes, String... vms) {
        Job j = new Job();
        j.name = name;
        j.domainId = DOMAIN;
        j.haloClientId = HALO_CLIENT;
        j.labId = lab.id;
        j.haloNotes = haloNotes;
        rl.insertJob(j);
        List<JobVm> list = new ArrayList<>();
        for (String v : vms) {
            JobVm jv = new JobVm();
            jv.name = v;
            list.add(jv);
        }
        rl.replaceJobVms(j.id, list);
        return j;
    }

    public Run run(Job j, String result, String ended, boolean dryRun, String... vmSpecs) {
        Run r = new Run();
        r.jobId = j.id;
        r.domainId = DOMAIN;
        r.haloClientId = HALO_CLIENT;
        r.trigger = "schedule";
        r.phase = "DONE";
        r.status = "Completed";
        r.result = result;
        r.dryRun = dryRun;
        r.started = Instant.parse(ended).minusSeconds(600);
        r.ended = Instant.parse(ended);
        r.queued = r.started.minusSeconds(30);
        r.manifestSha256 = "ab".repeat(32);
        r.worker = "rl-worker-p3";
        rl.insertRun(r);
        for (String spec : vmSpecs) {
            String[] p = spec.split("\\|", -1);
            RunVm v = new RunVm();
            v.runId = r.id;
            v.name = p[0];
            v.state = p[1];
            v.error = p.length > 2 && !p[2].isEmpty() ? p[2] : null;
            v.rpTime = r.started.minusSeconds(7200);
            v.rpoAgeSec = 7200L;
            v.bootSeconds = 95;
            v.checksJson = "[{\"type\":\"ping\",\"required\":true,\"ran\":true,\"passed\":true,\"skipped\":false,\"detail\":\"3 replies\",\"millis\":412},"
                    + "{\"type\":\"http\",\"required\":false,\"ran\":true,\"passed\":false,\"skipped\":false,\"detail\":\"status 503\",\"millis\":88}]";
            rl.insertRunVm(v);
        }
        return rl.findRun(r.id);
    }

    public RunRef ref(Run r) {
        return new RunRef(r.id, r.uuid, r.jobId, r.domainId, r.haloClientId, r.trigger, r.dryRun);
    }

    public ReportRow finish(Run r) {
        return engine.onRunFinished(ref(r), r.result, true);
    }
}
