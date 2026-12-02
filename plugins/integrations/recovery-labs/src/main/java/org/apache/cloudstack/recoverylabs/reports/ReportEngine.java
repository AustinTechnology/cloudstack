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
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.apache.cloudstack.recoverylabs.core.Redact;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.EvidenceStore;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Writes, shows and sends the reports (DESIGN 3.7, 8). A report is never edited: a regenerated report is a new row, and a Halo note refers to one row by id
 * and hash. A report holds artefact keys and hashes only and never pins an artefact. No thread is started here: {@link ReportManagerImpl} calls
 * {@link #onRunFinished} from the run thread and {@link #tick} from its own single-thread executor.
 */
public class ReportEngine {
    private static final Logger LOG = LogManager.getLogger(ReportEngine.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);
    static final Duration LINK_TTL = Duration.ofMinutes(10);
    static final Duration RETENTION_EVERY = Duration.ofHours(1);
    static final String ORIGIN = "recoverylabs";

    /** A report as it is shown: the stored page with its evidence links turned into short-lived URLs. */
    public static class Download {
        public String name;
        public String contentType;
        public String sha256;
        public long size;
        public String content;
        /** A presigned URL of the stored object when the evidence store has a public endpoint, else null. */
        public String url;
    }

    /** One Halo note: which ticket (by job and month), what text. */
    static class Note {
        String job;
        Long client;
        String dedupe;
        String summary;
        String details;
        String text;
    }

    private final ReportStore store;
    private final RlStore rl;
    private final ReportBuilder builder;
    private final Supplier<EvidenceStore> evidence;
    private final HaloGateway halo;
    private final HistoryService history;
    private final Clock clock;
    private final IntSupplier retentionDays;
    private Instant lastRetention = Instant.EPOCH;

    public ReportEngine(ReportStore store, RlStore rl, ReportBuilder builder, Supplier<EvidenceStore> evidence, HaloGateway halo, HistoryService history, Clock clock,
            IntSupplier retentionDays) {
        this.store = store;
        this.rl = rl;
        this.builder = builder;
        this.evidence = evidence;
        this.halo = halo;
        this.history = history;
        this.clock = clock;
        this.retentionDays = retentionDays;
    }

    // ---------------------------------------------------------------- generation

    private ReportRow newRow(String kind, long domainId, Instant now, String trigger, Long userId) {
        ReportRow r = new ReportRow();
        r.uuid = UUID.randomUUID().toString();
        r.kind = kind;
        r.domainId = domainId;
        r.generated = now;
        r.triggerKind = trigger;
        r.createdBy = userId;
        return r;
    }

    /** Puts the page in the evidence bucket (when the evidence lane is there) and in the table. False when a scheduled month was already taken. */
    private boolean write(ReportRow row, String html, Instant now) {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        row.body = html;
        row.size = bytes.length;
        row.sha256 = Artefact.sha256Of(bytes);
        StoredRef ref = null;
        EvidenceStore es = evidence.get();
        if (es == null) {
            row.storeDetail = "kept in the database only: the evidence lane is not installed";
        } else {
            try {
                Artefact a = new Artefact();
                a.name = row.name;
                a.contentType = "text/html; charset=utf-8";
                a.data = bytes;
                a.sha256 = row.sha256;
                a.captured = now;
                a.meta.put("report", row.uuid);
                ref = es.putReport(row.domainId, row.name, a);
                row.objectKey = ref.key;
                row.evidenceId = ref.id;
                row.storeDetail = "stored in the evidence bucket";
            } catch (RuntimeException e) {
                row.storeDetail = StringUtils.abbreviate("kept in the database only: the evidence bucket refused it (" + Redact.safe(e.getMessage()) + ")", 500);
                LOG.warn("Report {} was not stored in the evidence bucket: {}", row.uuid, e.getMessage());
            }
        }
        if (!store.insert(row)) {
            purgeQuietly(ref);
            return false;
        }
        return true;
    }

    private void purgeQuietly(StoredRef ref) {
        EvidenceStore es = evidence.get();
        if (ref != null && es != null) {
            try {
                es.purge(ref);
            } catch (RuntimeException e) {
                LOG.warn("Report object {} was not removed: {}", ref.key, e.getMessage());
            }
        }
    }

    private void generated(ReportRow row, Long userId) {
        history.record("report", row.uuid, "GENERATED", row.kind + " report " + row.name + " (" + row.sha256 + "): " + row.summary, userId);
    }

    /** Called by the run engine when a run is finished, in the run's thread. Dry runs have no report. Never throws a Halo failure at the engine. */
    public ReportRow onRunFinished(RunRef run, String result, boolean teardownComplete) {
        if (run.dryRun) {
            return null;
        }
        Run r = rl.findRun(run.id);
        if (r == null || r.dryRun) {
            return null;
        }
        return runReport(r, result, teardownComplete, "run", null, true);
    }

    /** An on-demand run report (generateRecoveryLabReport). */
    public ReportRow generateRun(long runId, Long userId) {
        Run r = rl.findRun(runId);
        if (r == null) {
            throw new IllegalArgumentException("The run does not exist");
        }
        if (r.dryRun) {
            throw new IllegalArgumentException("A dry run restored nothing and has no report");
        }
        if (!"DONE".equals(r.phase) || r.result == null) {
            throw new IllegalStateException("The run has not finished: a report is written when it has");
        }
        return runReport(r, r.result, !r.teardownIncomplete, "manual", userId, false);
    }

    private ReportRow runReport(Run r, String result, boolean teardownComplete, String trigger, Long userId, boolean autoNotes) {
        Instant now = clock.instant();
        ReportData.Run d = builder.run(r, result, teardownComplete, now);
        ReportRow row = newRow(ReportRow.RUN, r.domainId, now, trigger, userId);
        row.haloClientId = r.haloClientId;
        row.jobId = r.jobId;
        row.runId = r.id;
        row.runUuid = r.uuid;
        row.period = Periods.of(d.ended);
        row.name = "run-" + r.uuid + "-" + STAMP.format(now) + ".html";
        row.result = result;
        row.summary = ReportBuilder.runSummary(d);
        write(row, ReportRenderer.run(d), now);
        generated(row, userId);
        if (autoNotes) {
            try {
                autoRunNote(row, r);
            } catch (RuntimeException e) {
                LOG.warn("Halo note for report {} failed: {}", row.uuid, e.getMessage());
            }
        }
        return row;
    }

    /**
     * A monthly report of one customer (domain). A scheduled one carries a key that two management servers cannot both write; it returns null when the
     * month was already written.
     */
    public ReportRow generateMonthly(long domainId, String period, String trigger, Long userId) {
        Periods.parse(period);
        Instant now = clock.instant();
        if (Periods.start(period).isAfter(now)) {
            throw new IllegalArgumentException("period " + period + " has not started");
        }
        boolean scheduled = "schedule".equals(trigger);
        String key = "monthly:" + domainId + ":" + period;
        if (scheduled && store.scheduledExists(key)) {
            return null;
        }
        ReportData.Monthly d = builder.monthly(domainId, period, now);
        ReportRow row = newRow(ReportRow.MONTHLY, domainId, now, trigger, userId);
        for (Job j : jobsOf(domainId)) {
            if (row.haloClientId == null) {
                row.haloClientId = j.haloClientId;
            }
        }
        row.period = period;
        row.name = "monthly-" + period + "-d" + domainId + "-" + STAMP.format(now) + ".html";
        row.summary = ReportBuilder.monthlySummary(d);
        row.schedKey = scheduled ? key : null;
        if (!write(row, ReportRenderer.monthly(d), now)) {
            return null;
        }
        generated(row, userId);
        if (scheduled) {
            try {
                List<Job> always = new ArrayList<>();
                for (Job j : jobsOf(domainId)) {
                    if ("always".equals(j.haloNotes)) {
                        always.add(j);
                    }
                }
                if (always.isEmpty()) {
                    setHalo(row, ReportRow.HALO_NONE, "no job of this customer sends monthly notes (halo_notes is not always)", null, null, null, null);
                } else {
                    deliver(row, monthlyNotes(row, d.customer, always));
                }
            } catch (RuntimeException e) {
                LOG.warn("Halo note for report {} failed: {}", row.uuid, e.getMessage());
            }
        }
        return row;
    }

    private List<Job> jobsOf(long domainId) {
        List<Job> out = new ArrayList<>();
        for (Job j : rl.listJobs()) {
            if (j.domainId == domainId) {
                out.add(j);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- Halo

    private void autoRunNote(ReportRow row, Run r) {
        Job job = rl.findJob(r.jobId);
        if (job == null) {
            return;
        }
        String mode = job.haloNotes == null ? "on_failure" : job.haloNotes;
        if ("off".equals(mode)) {
            setHalo(row, ReportRow.HALO_NONE, "Halo notes are off for this job", null, null, null, null);
            return;
        }
        boolean failed = ReportBuilder.failed(row.result);
        boolean again = ReportBuilder.passed(row.result) && store.failureNoted(job.id, HaloText.dedupe(job.uuid, row.period));
        if (!failed && !again) {
            setHalo(row, ReportRow.HALO_NONE, "no note is due: the run did not fail and no failure of this month was noted", null, null, null, null);
            return;
        }
        deliver(row, runNotes(row, job, again));
    }

    private List<Note> runNotes(ReportRow row, Job job, boolean again) {
        Note n = new Note();
        n.job = job.name;
        n.client = row.haloClientId != null ? row.haloClientId : job.haloClientId;
        n.dedupe = HaloText.dedupe(job.uuid, row.period);
        String customer = builder.customer(n.client, row.domainId);
        n.summary = HaloText.ticketSummary(job.name, row.period, false);
        n.details = HaloText.ticketDetails(customer, job.name, row.period, false);
        n.text = HaloText.runNote(row, job.name, again);
        return Collections.singletonList(n);
    }

    private List<Note> monthlyNotes(ReportRow row, String customer, List<Job> jobs) {
        List<Note> out = new ArrayList<>();
        for (Job j : jobs) {
            Note n = new Note();
            n.job = j.name;
            n.client = j.haloClientId != null ? j.haloClientId : row.haloClientId;
            n.dedupe = HaloText.dedupe(j.uuid, row.period);
            n.summary = HaloText.ticketSummary(j.name, row.period, true);
            n.details = HaloText.ticketDetails(customer, j.name, row.period, true);
            n.text = HaloText.monthlyNote(row, customer, j.name);
            out.add(n);
        }
        return out;
    }

    /** Re-sends one report to Halo (sendRecoveryLabReportToHalo), whatever the job's halo_notes says. */
    public ReportRow sendToHalo(long reportId) {
        ReportRow row = store.find(reportId);
        if (row == null) {
            throw new IllegalArgumentException("The report does not exist");
        }
        List<Note> notes;
        if (ReportRow.RUN.equals(row.kind)) {
            Job job = row.jobId == null ? null : rl.findJob(row.jobId);
            if (job == null) {
                throw new IllegalStateException("The verification job of this report no longer exists");
            }
            boolean again = ReportBuilder.passed(row.result) && store.failureNoted(job.id, HaloText.dedupe(job.uuid, row.period));
            notes = runNotes(row, job, again);
        } else {
            notes = monthlyNotes(row, builder.customer(row.haloClientId, row.domainId), jobsOf(row.domainId));
        }
        deliver(row, notes);
        return row;
    }

    private void setHalo(ReportRow row, String state, String detail, String text, String dedupe, Long ticket, Instant sent) {
        row.haloNoteState = state;
        row.haloNoteDetail = StringUtils.abbreviate(detail, 1000);
        row.haloNoteText = text;
        row.haloDedupe = dedupe;
        row.haloTicketId = ticket;
        row.haloSent = sent;
        store.saveHalo(row);
        history.record("report", row.uuid, "HALO_NOTE", state + ": " + detail, null);
    }

    /** Applies the effective mode: off records that nothing was sent, dry run records the intended text, live opens or finds the ticket and adds a private note. */
    private void deliver(ReportRow row, List<Note> notes) {
        StringBuilder text = new StringBuilder();
        for (Note n : notes) {
            if (text.length() > 0) {
                text.append("\n---\n");
            }
            text.append(notes.size() > 1 ? "[" + n.job + "] " : "").append(n.text);
        }
        String dedupe = notes.isEmpty() ? null : notes.get(0).dedupe;
        if (notes.isEmpty()) {
            setHalo(row, ReportRow.HALO_NONE, "no job of this customer has a Halo note to send", null, null, null, null);
            return;
        }
        Mode mode = halo.effectiveMode();
        if (mode == Mode.OFF) {
            String missing = halo.unavailable();
            setHalo(row, ReportRow.HALO_OFF, missing != null ? "nothing sent: " + missing : "Halo mode is off: nothing sent", text.toString(), dedupe, null, null);
            return;
        }
        if (mode == Mode.DRYRUN) {
            setHalo(row, ReportRow.HALO_DRY_RUN, "dry run: nothing sent", text.toString(), dedupe, null, null);
            return;
        }
        String why = halo.unavailable();
        if (why != null) {
            setHalo(row, ReportRow.HALO_FAILED, "nothing sent: " + why, text.toString(), dedupe, null, null);
            return;
        }
        List<String> ids = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Long first = null;
        for (Note n : notes) {
            if (n.client == null) {
                errors.add(n.job + ": no Halo client is mapped to the job");
                continue;
            }
            try {
                TicketRef t = halo.openOrCorrelate(new TicketIntent(n.dedupe, n.client, n.summary, n.details, false, ORIGIN));
                halo.addNote(t, n.text);
                if (t.getHaloTicketId() != null) {
                    ids.add(String.valueOf(t.getHaloTicketId()));
                    if (first == null) {
                        first = t.getHaloTicketId();
                    }
                }
            } catch (RuntimeException e) {
                errors.add(n.job + ": " + StringUtils.abbreviate(Redact.safe(e.getMessage()), 200));
            }
        }
        if (errors.isEmpty()) {
            setHalo(row, ReportRow.HALO_SENT, ids.isEmpty() ? "handed to HaloPSA (no ticket id yet)" : "sent as a private note to Halo ticket " + String.join(", ", ids),
                    text.toString(), dedupe, first, clock.instant());
        } else {
            setHalo(row, ReportRow.HALO_FAILED, "not sent: " + String.join("; ", errors), text.toString(), dedupe, first, null);
        }
    }

    // ---------------------------------------------------------------- download

    /** The stored page, checked against its hash, with evidence links resolved for {@link #LINK_TTL}. Fails loudly when the stored bytes changed. */
    public Download download(ReportRow row) {
        String body = store.body(row.id);
        if (body == null) {
            throw new IllegalStateException("The report body is missing");
        }
        String actual = Artefact.sha256Of(body.getBytes(StandardCharsets.UTF_8));
        if (!actual.equalsIgnoreCase(row.sha256)) {
            throw new IllegalStateException("The stored report does not match its recorded hash (expected " + row.sha256 + ", read " + actual + ")");
        }
        Download d = new Download();
        d.name = row.name;
        d.contentType = "text/html; charset=utf-8";
        d.sha256 = row.sha256;
        d.size = row.size;
        d.content = ReportRenderer.resolveLinks(body, this::evidenceUrl);
        EvidenceStore es = evidence.get();
        if (es != null && row.objectKey != null) {
            try {
                StoredRef ref = new StoredRef();
                ref.id = row.evidenceId;
                ref.key = row.objectKey;
                ref.sha256 = row.sha256;
                URI u = es.downloadUrl(ref, LINK_TTL);
                d.url = u == null ? null : u.toString();
            } catch (RuntimeException e) {
                LOG.debug("No download URL for report {}: {}", row.uuid, e.getMessage());
            }
        }
        return d;
    }

    private String evidenceUrl(String id) {
        EvidenceStore es = evidence.get();
        if (es == null) {
            return null;
        }
        ReportData.Artefact a = builder.evidence(id);
        if (!a.found || a.purged || a.key == null) {
            return null;
        }
        try {
            StoredRef ref = new StoredRef();
            ref.id = a.id;
            ref.key = a.key;
            ref.sha256 = a.sha256;
            URI u = es.downloadUrl(ref, LINK_TTL);
            return u == null ? null : u.toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- timer

    /** One pass of the lane's timer: the monthly reports that are due, and (hourly) the retention purge. */
    public void tick() {
        Instant now = clock.instant();
        String period = Periods.due(now);
        if (period != null) {
            for (Long domainId : builder.domainsFor(period)) {
                try {
                    generateMonthly(domainId, period, "schedule", null);
                } catch (RuntimeException e) {
                    LOG.warn("Monthly report {} of domain {} failed: {}", period, domainId, e.getMessage());
                }
            }
        }
        if (Duration.between(lastRetention, now).compareTo(RETENTION_EVERY) >= 0) {
            lastRetention = now;
            purgeExpired(now);
        }
    }

    /** Removes reports older than {@code recoverylabs.retention.report.days}: the row and the report's own bucket object, never the evidence it names. */
    int purgeExpired(Instant now) {
        int days = retentionDays.getAsInt();
        if (days <= 0) {
            return 0;
        }
        int n = 0;
        for (ReportRow r : store.older(now.minus(Duration.ofDays(days)), 200)) {
            if (r.evidenceId != null && r.objectKey != null) {
                StoredRef ref = new StoredRef();
                ref.id = r.evidenceId;
                ref.key = r.objectKey;
                ref.sha256 = r.sha256;
                purgeQuietly(ref);
            }
            store.delete(r.id);
            history.record("report", r.uuid, "EXPIRED", "report " + r.name + " removed after " + days + " days (SHA-256 " + r.sha256 + ")", null);
            n++;
        }
        return n;
    }
}
