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

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.core.Redact;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Artefact;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Check;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Monthly;
import org.apache.cloudstack.recoverylabs.reports.ReportData.NeverVerified;
import org.apache.cloudstack.recoverylabs.reports.ReportData.OpenFailure;
import org.apache.cloudstack.recoverylabs.reports.ReportData.VerifiedVm;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Vm;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Gathers what a report says from the run tables, the evidence index and the names (DESIGN 8). Reads only. */
public class ReportBuilder {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Runs a monthly report looks at per customer. A customer with more than this in a month is cut off, newest kept. */
    static final int RUN_LIMIT = 5000;
    static final String STALE = "Failed (stale backup)";
    static final String VERIFIED = "Verified";
    static final String WARNINGS = "Verified with warnings";
    static final String NOT_VERIFIED = "Not verified";
    static final String ERROR = "Error";
    static final String CANCELLED = "Cancelled";

    private final RlStore store;
    private final Names names;
    private final EvidenceIndex evidence;

    public ReportBuilder(RlStore store, Names names, EvidenceIndex evidence) {
        this.store = store;
        this.names = names;
        this.evidence = evidence;
    }

    public static boolean passed(String result) {
        return VERIFIED.equals(result) || WARNINGS.equals(result);
    }

    public static boolean failed(String result) {
        return NOT_VERIFIED.equals(result) || ERROR.equals(result);
    }

    /** The customer's name: the Halo client's, else the domain's. */
    public String customer(Long haloClientId, long domainId) {
        String n = names.haloClient(haloClientId);
        if (n == null) {
            n = names.domain(domainId);
        }
        return n == null ? "domain " + domainId : n;
    }

    // ---------------------------------------------------------------- run

    /**
     * @param result the verdict the engine hands to the listener (the stored row may not carry it yet)
     * @param now the end time to show when the row has none yet
     */
    public ReportData.Run run(Run r, String result, boolean teardownComplete, Instant now) {
        Job job = store.findJob(r.jobId);
        Lab lab = job == null ? null : store.findLab(job.labId);
        ReportData.Run d = new ReportData.Run();
        d.uuid = r.uuid;
        d.customer = customer(r.haloClientId, r.domainId);
        d.domain = names.domain(r.domainId);
        d.job = job == null ? "job " + r.jobId : job.name;
        d.lab = lab == null ? "" : lab.name;
        d.trigger = r.trigger;
        d.result = result;
        d.status = r.status;
        d.queued = r.queued;
        d.started = r.started;
        d.ended = r.ended != null ? r.ended : now;
        d.message = Redact.safe(r.message);
        d.teardownComplete = teardownComplete;
        d.manifestSha256 = r.manifestSha256;
        d.workerPyzSha256 = evidence.workerPyz(r.worker);
        d.generated = now;
        for (RunVm v : store.runVms(r.id)) {
            d.vms.add(vm(v));
        }
        return d;
    }

    private Vm vm(RunVm v) {
        Vm x = new Vm();
        x.name = v.name;
        x.state = v.state;
        x.bootGroup = v.bootGroup;
        x.required = v.required;
        x.restorePointTime = v.rpTime;
        x.rpoAgeSec = v.rpoAgeSec;
        x.bootSeconds = v.bootSeconds;
        x.warnings = Redact.safe(v.warnings);
        x.error = Redact.safe(v.error);
        if (StringUtils.isNotBlank(v.checksJson)) {
            try {
                for (JsonNode n : MAPPER.readTree(v.checksJson)) {
                    Check c = new Check();
                    c.type = n.path("type").asText("");
                    c.required = n.path("required").asBoolean(true);
                    c.ran = n.path("ran").asBoolean(false);
                    c.passed = n.path("passed").asBoolean(false);
                    c.skipped = n.path("skipped").asBoolean(false);
                    c.detail = n.path("detail").asText("");
                    c.millis = n.has("millis") ? n.get("millis").asLong() : null;
                    x.checks.add(c);
                }
            } catch (java.io.IOException e) {
                x.warnings = StringUtils.join(new String[] {x.warnings, "The check results could not be read."}, " ").trim();
            }
        }
        if (StringUtils.isNotBlank(v.screenshotEvidenceId)) {
            x.screenshot = evidence.find(v.screenshotEvidenceId.trim());
        }
        if (StringUtils.isNotBlank(v.fileEvidenceIds)) {
            for (String id : v.fileEvidenceIds.split(",")) {
                if (!id.trim().isEmpty()) {
                    x.proofs.add(evidence.find(id.trim()));
                }
            }
        }
        return x;
    }

    /** One line for a Halo note and the report list: the verdict and what each VM came to. */
    public static String runSummary(ReportData.Run d) {
        StringBuilder b = new StringBuilder();
        b.append(d.result).append(": ");
        List<String> parts = new ArrayList<>();
        for (Vm v : d.vms) {
            String s = v.name + " " + v.state;
            if (v.error != null && !v.error.isEmpty() && !"HEALTHY".equals(v.state)) {
                s += " (" + v.error + ")";
            }
            parts.add(s);
        }
        b.append(parts.isEmpty() ? "no VM was restored" : String.join("; ", parts));
        return StringUtils.abbreviate(b.toString(), 480);
    }

    // ---------------------------------------------------------------- monthly

    private static Instant when(Run r) {
        return r.ended != null ? r.ended : r.started != null ? r.started : r.queued;
    }

    private static boolean counts(Run r) {
        return !r.dryRun && r.result != null && "DONE".equals(r.phase);
    }

    /** The domains a monthly report is due for: those with an enabled job, and those with a run in the month. */
    public Set<Long> domainsFor(String period) {
        Instant from = Periods.start(period);
        Instant to = Periods.end(period);
        Set<Long> out = new HashSet<>();
        for (Job j : store.listJobs()) {
            if ("Enabled".equals(j.state)) {
                out.add(j.domainId);
            }
        }
        for (Run r : store.listRuns(null, null, RUN_LIMIT)) {
            Instant t = counts(r) ? when(r) : null;
            if (t != null && !t.isBefore(from) && t.isBefore(to)) {
                out.add(r.domainId);
            }
        }
        return out;
    }

    public Monthly monthly(long domainId, String period, Instant now) {
        Instant from = Periods.start(period);
        Instant to = Periods.end(period);
        Monthly m = new Monthly();
        m.period = period;
        m.periodStart = from;
        m.periodEnd = to;
        m.generated = now;
        m.domain = names.domain(domainId);
        List<Job> jobs = new ArrayList<>();
        Long client = null;
        for (Job j : store.listJobs()) {
            if (j.domainId == domainId) {
                jobs.add(j);
                if (client == null && j.haloClientId != null) {
                    client = j.haloClientId;
                }
            }
        }
        m.customer = customer(client, domainId);
        Map<Long, Job> byId = new HashMap<>();
        for (Job j : jobs) {
            byId.put(j.id, j);
        }
        List<Run> all = new ArrayList<>(store.listRuns(null, domainId, RUN_LIMIT));
        all.sort((a, b) -> {
            int c = when(b).compareTo(when(a));
            return c != 0 ? c : Long.compare(b.id, a.id);
        });
        List<Run> inMonth = new ArrayList<>();
        for (Run r : all) {
            Instant t = counts(r) ? when(r) : null;
            if (t != null && !t.isBefore(from) && t.isBefore(to)) {
                inMonth.add(r);
            }
        }
        Map<String, VerifiedVm> latest = new LinkedHashMap<>();
        Map<String, String> lastReason = new HashMap<>();
        Set<Long> jobsWithRuns = new HashSet<>();
        // oldest first, so a later run replaces an earlier one
        for (int i = inMonth.size() - 1; i >= 0; i--) {
            Run r = inMonth.get(i);
            Job job = byId.get(r.jobId);
            String jobName = job == null ? "job " + r.jobId : job.name;
            jobsWithRuns.add(r.jobId);
            m.runs++;
            switch (r.result) {
                case VERIFIED:
                    m.verified++;
                    break;
                case WARNINGS:
                    m.warnings++;
                    break;
                case NOT_VERIFIED:
                    m.notVerified++;
                    break;
                case ERROR:
                    m.errors++;
                    break;
                case CANCELLED:
                    m.cancelled++;
                    break;
                default:
                    break;
            }
            for (RunVm v : store.runVms(r.id)) {
                String key = r.jobId + "/" + v.name;
                // a VM that came up healthy is verified even when another VM failed the run, but not in a cancelled run or one that ended in a machinery error
                if ("HEALTHY".equals(v.state) && !CANCELLED.equals(r.result) && !ERROR.equals(r.result)) {
                    VerifiedVm x = new VerifiedVm();
                    x.job = jobName;
                    x.vm = v.name;
                    x.runUuid = r.uuid;
                    x.restorePointTime = v.rpTime;
                    x.rpoAgeSec = v.rpoAgeSec;
                    x.verified = when(r);
                    latest.put(key, x);
                } else {
                    lastReason.put(key, v.state + (StringUtils.isBlank(v.error) ? "" : ": " + Redact.safe(v.error)));
                    if (v.error != null && v.error.startsWith(STALE)) {
                        NeverVerified s = new NeverVerified();
                        s.job = jobName;
                        s.vm = v.name;
                        s.reason = Redact.safe(v.error);
                        m.stale.add(s);
                    }
                }
            }
        }
        m.latestVerified.addAll(latest.values());
        for (Job j : jobs) {
            if (!"Enabled".equals(j.state) && !jobsWithRuns.contains(j.id)) {
                continue;
            }
            for (JobVm jv : store.jobVms(j.id)) {
                if (latest.containsKey(j.id + "/" + jv.name)) {
                    continue;
                }
                NeverVerified n = new NeverVerified();
                n.job = j.name;
                n.vm = jv.name;
                String why = lastReason.get(j.id + "/" + jv.name);
                n.reason = why != null ? why : jobsWithRuns.contains(j.id) ? "no run restored this VM" : "no run this month";
                m.neverVerified.add(n);
            }
        }
        Set<Long> seen = new HashSet<>();
        for (Run r : all) {
            if (!counts(r) || CANCELLED.equals(r.result) || !seen.add(r.jobId)) {
                continue;
            }
            if (failed(r.result) && byId.containsKey(r.jobId)) {
                OpenFailure f = new OpenFailure();
                f.job = byId.get(r.jobId).name;
                f.runUuid = r.uuid;
                f.result = r.result;
                f.when = when(r);
                f.message = Redact.safe(r.message);
                m.openFailures.add(f);
            }
        }
        return m;
    }

    /** One line for the list and a Halo note. */
    public static String monthlySummary(Monthly m) {
        Double rate = m.passRate();
        return m.runs + " runs" + (rate == null ? "" : String.format(", %.1f %% verified", rate)) + "; " + m.neverVerified.size() + " VM(s) never verified; "
                + m.stale.size() + " stale; " + m.openFailures.size() + " open failure(s)";
    }

    /** The evidence row behind an id, for resolving a link. */
    public Artefact evidence(String id) {
        return evidence.find(id);
    }
}
