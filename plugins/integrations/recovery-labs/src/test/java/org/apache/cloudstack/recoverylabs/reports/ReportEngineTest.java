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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;

import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.junit.Test;

/** The engine over scripted fakes: when a report is written, what Halo is told in each mode, how a report is shown, kept and removed. */
public class ReportEngineTest {
    private static final String ENDED = "2026-12-02T16:10:00Z";

    private static Run failedRun(Fixture f, Job j) {
        return f.run(j, "Not verified", ENDED, false, "dc01|HEALTHY", "sql01|UNHEALTHY|Failed (stale backup): the latest restore point is 90 h old");
    }

    // ---------------------------------------------------------------- run report

    @Test
    public void aFinishedRunWritesItsReportThroughPutReportAndNeverPinsEvidence() {
        Fixture f = new Fixture();
        f.index.add("ev-shot", "runs/d/r/dc01/screenshot.png", "c1".repeat(32), 5000, null, null);
        Run r = failedRun(f, f.job);
        ReportRow row = f.finish(r);
        assertNotNull(row);
        assertEquals(1, f.evidence.reports.size());
        Artefact a = f.evidence.reports.get(0);
        assertEquals("text/html; charset=utf-8", a.contentType);
        assertEquals("the hash is of the stored bytes", Artefact.sha256Of(a.data), row.sha256);
        assertEquals(a.data.length, row.size);
        assertEquals("reports/dom-7/" + row.name, row.objectKey);
        assertEquals("ev-1", row.evidenceId);
        assertEquals("stored in the evidence bucket", row.storeDetail);
        assertTrue(row.name.startsWith("run-" + r.uuid + "-") && row.name.endsWith(".html"));
        assertEquals(ReportRow.RUN, row.kind);
        assertEquals("2026-12", row.period);
        assertEquals("Not verified", row.result);
        assertEquals("run", row.triggerKind);
        assertEquals(r.id, (long) row.runId);
        assertEquals(f.job.id, (long) row.jobId);
        String html = new String(a.data, StandardCharsets.UTF_8);
        assertTrue(html.contains("Acme Pty Ltd") && html.contains("dc01") && html.contains("sql01"));
        assertTrue("the worker hash comes from the worker's row", html.contains("9f".repeat(32)));
        assertEquals(1, f.store.all().size());
        assertTrue(f.historyLines.get(0).startsWith("report GENERATED"));
    }

    @Test
    public void aDryRunHasNoReport() {
        Fixture f = new Fixture();
        Run r = f.run(f.job, "Not verified", ENDED, true, "dc01|PENDING");
        assertNull(f.finish(r));
        assertNull("and the listener flag alone is enough", f.engine.onRunFinished(new RunRef(r.id, r.uuid, r.jobId, r.domainId, 42L, "manual", true), "Not verified", true));
        assertTrue(f.store.all().isEmpty());
        assertTrue(f.evidence.reports.isEmpty());
        try {
            f.engine.generateRun(r.id, 1L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("dry run"));
        }
    }

    @Test
    public void aRegeneratedReportIsANewRowAndTheOldOneIsNotTouched() {
        Fixture f = new Fixture();
        Run r = f.run(f.job, "Verified", ENDED, false, "dc01|HEALTHY");
        ReportRow first = f.finish(r);
        String firstBody = f.store.body(first.id);
        f.clock.set("2026-12-02T16:20:00Z");
        ReportRow second = f.engine.generateRun(r.id, 5L);
        assertNotEquals(first.id, second.id);
        assertNotEquals(first.uuid, second.uuid);
        assertNotEquals(first.name, second.name);
        assertEquals("manual", second.triggerKind);
        assertEquals(5L, (long) second.createdBy);
        assertEquals(2, f.store.all().size());
        assertEquals(firstBody, f.store.body(first.id));
        assertEquals(first.sha256, f.store.find(first.id).sha256);
    }

    @Test
    public void aRunThatIsNotDoneHasNoOnDemandReport() {
        Fixture f = new Fixture();
        Run r = f.run(f.job, null, ENDED, false, "dc01|PENDING");
        r.phase = "RESTORING";
        f.rl.saveRun(r);
        try {
            f.engine.generateRun(r.id, 1L);
            fail();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("not finished"));
        }
        try {
            f.engine.generateRun(9999, 1L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("does not exist"));
        }
    }

    @Test
    public void withoutTheEvidenceLaneTheReportIsKeptInTheDatabase() {
        Fixture f = new Fixture();
        f.evidenceInstalled = false;
        ReportRow row = f.finish(f.run(f.job, "Verified", ENDED, false, "dc01|HEALTHY"));
        assertNull(row.objectKey);
        assertTrue(row.storeDetail.contains("evidence lane is not installed"));
        assertNotNull(f.engine.download(f.store.find(row.id)).content);
    }

    @Test
    public void aRefusedBucketPutStillKeepsTheReportAndSaysWhy() {
        Fixture f = new Fixture();
        f.evidence.putFailure = new IllegalStateException("bucket unreachable password=hunter2");
        ReportRow row = f.finish(f.run(f.job, "Verified", ENDED, false, "dc01|HEALTHY"));
        assertNull(row.objectKey);
        assertTrue(row.storeDetail.contains("bucket unreachable"));
        assertFalse("secrets are redacted", row.storeDetail.contains("hunter2"));
        assertEquals(1, f.store.all().size());
    }

    // ---------------------------------------------------------------- Halo

    @Test
    public void aFailedRunInDryRunRecordsNothingSentAndTheIntendedText() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.DRYRUN;
        ReportRow row = f.store.find(f.finish(failedRun(f, f.job)).id);
        assertEquals(ReportRow.HALO_DRY_RUN, row.haloNoteState);
        assertEquals("dry run: nothing sent", row.haloNoteDetail);
        assertTrue(row.haloNoteText.contains("Austin Cloud") && row.haloNoteText.contains("nightly") && row.haloNoteText.contains(row.sha256));
        assertTrue(f.halo.intents.isEmpty() && f.halo.notes.isEmpty());
        assertNull(row.haloSent);
        assertEquals("recoverylabs:" + f.job.uuid + ":2026-12", row.haloDedupe);
    }

    @Test
    public void aFailedRunLiveOpensOnePrivateTicketPerJobPerMonthAndAddsAPrivateNote() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        ReportRow row = f.store.find(f.finish(failedRun(f, f.job)).id);
        assertEquals(ReportRow.HALO_SENT, row.haloNoteState);
        assertEquals(9001L, (long) row.haloTicketId);
        assertNotNull(row.haloSent);
        assertEquals(1, f.halo.intents.size());
        TicketIntent i = f.halo.intents.get(0);
        assertEquals("recoverylabs:" + f.job.uuid + ":2026-12", i.getDedupeKey());
        assertEquals(42L, i.getHaloClientId());
        assertFalse("never visible to the customer", i.isCustomerVisible());
        assertEquals("recoverylabs", i.getOriginTag());
        assertTrue(i.getSummary().contains("Austin Cloud") && i.getSummary().contains("nightly"));
        assertEquals(1, f.halo.notes.size());
        assertTrue(f.halo.notes.get(0).contains(row.sha256) && f.halo.notes.get(0).contains("sql01 UNHEALTHY"));
        // a second failure in the same month uses the same dedupe key, so HaloPSA correlates it with the open ticket
        f.clock.set("2026-12-09T16:10:00Z");
        f.finish(f.run(f.job, "Not verified", "2026-12-09T16:10:00Z", false, "dc01|UNHEALTHY|boom"));
        assertEquals(2, f.halo.intents.size());
        assertEquals(f.halo.intents.get(0).getDedupeKey(), f.halo.intents.get(1).getDedupeKey());
    }

    @Test
    public void everyTextWrittenToHaloSaysAustinCloudNeverCloudStack() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.finish(failedRun(f, f.job));
        f.finish(f.run(f.job, "Verified", "2026-12-10T16:10:00Z", false, "dc01|HEALTHY"));
        f.job.haloNotes = "always";
        f.rl.saveJob(f.job);
        f.engine.generateMonthly(Fixture.DOMAIN, "2026-11", "schedule", null);
        assertTrue(f.halo.notes.size() >= 3);
        StringBuilder all = new StringBuilder();
        for (String n : f.halo.notes) {
            all.append(n);
        }
        for (TicketIntent i : f.halo.intents) {
            all.append(i.getSummary()).append(i.getDetails());
        }
        for (ReportRow r : f.store.all()) {
            all.append(r.haloNoteText).append(r.summary).append(r.body);
        }
        assertFalse(all.toString().toLowerCase().contains("cloudstack"));
        assertTrue(all.toString().contains("Austin Cloud"));
    }

    @Test
    public void offModeRecordsThatNothingWasSent() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.OFF;
        ReportRow row = f.store.find(f.finish(failedRun(f, f.job)).id);
        assertEquals(ReportRow.HALO_OFF, row.haloNoteState);
        assertTrue(row.haloNoteDetail.contains("off") && row.haloNoteDetail.contains("nothing sent"));
        assertNotNull(row.haloNoteText);
        assertTrue(f.halo.intents.isEmpty());
        // with no HaloPSA at all the effective mode is off too, and the row says why
        f.halo.unavailable = "HaloPSA is not installed";
        ReportRow none = f.store.find(f.engine.sendToHalo(row.id).id);
        assertEquals(ReportRow.HALO_OFF, none.haloNoteState);
        assertEquals("nothing sent: HaloPSA is not installed", none.haloNoteDetail);
    }

    @Test
    public void theJobsHaloNotesSettingDecidesWhatIsSentAutomatically() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.job.haloNotes = "off";
        f.rl.saveJob(f.job);
        ReportRow off = f.store.find(f.finish(failedRun(f, f.job)).id);
        assertEquals(ReportRow.HALO_NONE, off.haloNoteState);
        assertTrue(off.haloNoteDetail.contains("off for this job"));
        assertTrue(f.halo.intents.isEmpty());
        // on_failure: a verified run with no failure noted this month sends nothing
        f.job.haloNotes = "on_failure";
        f.rl.saveJob(f.job);
        ReportRow ok = f.store.find(f.finish(f.run(f.job, "Verified", "2026-12-12T16:10:00Z", false, "dc01|HEALTHY")).id);
        assertEquals(ReportRow.HALO_NONE, ok.haloNoteState);
        assertTrue(f.halo.intents.isEmpty());
        // a warning is not a failure either
        ReportRow warn = f.store.find(f.finish(f.run(f.job, "Verified with warnings", "2026-12-13T16:10:00Z", false, "dc01|HEALTHY")).id);
        assertEquals(ReportRow.HALO_NONE, warn.haloNoteState);
        // a cancelled run is not a failure
        ReportRow cancelled = f.store.find(f.finish(f.run(f.job, "Cancelled", "2026-12-14T16:10:00Z", false, "dc01|PENDING")).id);
        assertEquals(ReportRow.HALO_NONE, cancelled.haloNoteState);
        assertTrue(f.halo.intents.isEmpty());
        // Error is
        ReportRow err = f.store.find(f.finish(f.run(f.job, "Error", "2026-12-15T16:10:00Z", false, "dc01|PENDING")).id);
        assertEquals(ReportRow.HALO_SENT, err.haloNoteState);
    }

    @Test
    public void aVerifiedRunAfterANotedFailureOfTheMonthSaysVerifiedAgain() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.finish(failedRun(f, f.job));
        f.halo.notes.clear();
        ReportRow again = f.store.find(f.finish(f.run(f.job, "Verified", "2026-12-20T16:10:00Z", false, "dc01|HEALTHY", "sql01|HEALTHY")).id);
        assertEquals(ReportRow.HALO_SENT, again.haloNoteState);
        assertEquals(1, f.halo.notes.size());
        assertTrue(f.halo.notes.get(0).contains("verified again"));
        assertEquals("the ticket is left for the technician: no resolve call exists on the gateway", 2, f.halo.intents.size());
    }

    @Test
    public void aFailureInAnEarlierMonthIsNotNotedAsVerifiedAgain() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.finish(f.run(f.job, "Not verified", "2026-11-20T16:10:00Z", false, "dc01|UNHEALTHY|x"));
        f.halo.intents.clear();
        ReportRow ok = f.store.find(f.finish(f.run(f.job, "Verified", "2026-12-02T16:10:00Z", false, "dc01|HEALTHY")).id);
        assertEquals(ReportRow.HALO_NONE, ok.haloNoteState);
        assertTrue(f.halo.intents.isEmpty());
    }

    @Test
    public void aFailedNoteInDryRunStillCountsAsNotedSoTheLaterVerifiedNoteIsRecorded() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.DRYRUN;
        f.finish(failedRun(f, f.job));
        ReportRow again = f.store.find(f.finish(f.run(f.job, "Verified", "2026-12-20T16:10:00Z", false, "dc01|HEALTHY")).id);
        assertEquals(ReportRow.HALO_DRY_RUN, again.haloNoteState);
        assertTrue(again.haloNoteText.contains("verified again"));
    }

    @Test
    public void aHaloFailureIsRecordedAndNeverReachesTheRunEngine() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.halo.failure = new IllegalStateException("429 too many requests token=abc123");
        ReportRow row = f.store.find(f.finish(failedRun(f, f.job)).id);
        assertEquals(ReportRow.HALO_FAILED, row.haloNoteState);
        assertTrue(row.haloNoteDetail.contains("429"));
        assertFalse(row.haloNoteDetail.contains("abc123"));
        assertNull(row.haloSent);
        assertNotNull("the report itself is kept", f.store.body(row.id));
    }

    @Test
    public void liveWithoutAHaloTicketServiceFailsClearly() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.halo.unavailable = "HaloPSA is not installed";
        ReportRow row = f.store.find(f.finish(failedRun(f, f.job)).id);
        assertEquals(ReportRow.HALO_FAILED, row.haloNoteState);
        assertTrue(row.haloNoteDetail.contains("HaloPSA is not installed"));
        assertTrue(f.halo.intents.isEmpty());
    }

    @Test
    public void aJobWithNoHaloClientSendsNothingAndSaysSo() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.job.haloClientId = null;
        f.rl.saveJob(f.job);
        Run r = failedRun(f, f.job);
        r.haloClientId = null;
        f.rl.saveRun(r);
        ReportRow row = f.store.find(f.finish(r).id);
        assertEquals(ReportRow.HALO_FAILED, row.haloNoteState);
        assertTrue(row.haloNoteDetail.contains("no Halo client"));
        assertTrue(f.halo.intents.isEmpty());
    }

    @Test
    public void sendRecoveryLabReportToHaloResendsWhateverTheJobSays() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.DRYRUN;
        f.job.haloNotes = "off";
        f.rl.saveJob(f.job);
        ReportRow row = f.finish(failedRun(f, f.job));
        assertEquals(ReportRow.HALO_NONE, f.store.find(row.id).haloNoteState);
        ReportRow dry = f.engine.sendToHalo(row.id);
        assertEquals(ReportRow.HALO_DRY_RUN, dry.haloNoteState);
        f.halo.mode = Mode.LIVE;
        ReportRow sent = f.engine.sendToHalo(row.id);
        assertEquals(ReportRow.HALO_SENT, sent.haloNoteState);
        assertEquals(1, f.halo.notes.size());
        assertEquals("the stored report is untouched", row.sha256, f.store.find(row.id).sha256);
        try {
            f.engine.sendToHalo(9999);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("does not exist"));
        }
    }

    // ---------------------------------------------------------------- monthly

    @Test
    public void theMonthlyReportIsWrittenOnTheFirstAt0900AwstOncePerCustomer() {
        Fixture f = new Fixture();
        f.clock.set("2026-12-01T00:59:00Z");
        f.finish(f.run(f.job, "Verified", "2026-11-15T16:10:00Z", false, "dc01|HEALTHY", "sql01|HEALTHY"));
        f.engine.tick();
        assertTrue("08:59 AWST: not yet", f.store.all().stream().noneMatch(r -> ReportRow.MONTHLY.equals(r.kind)));
        f.clock.set("2026-12-01T01:00:00Z");
        f.engine.tick();
        assertEquals(1, f.store.all().stream().filter(r -> ReportRow.MONTHLY.equals(r.kind)).count());
        ReportRow m = f.store.all().stream().filter(r -> ReportRow.MONTHLY.equals(r.kind)).findFirst().get();
        assertEquals("2026-11", m.period);
        assertEquals("schedule", m.triggerKind);
        assertEquals("monthly:7:2026-11", m.schedKey);
        assertEquals(Fixture.DOMAIN, m.domainId);
        assertEquals(42L, (long) m.haloClientId);
        // the next tick, and a second management server's tick, write nothing more
        f.clock.set("2026-12-01T01:05:00Z");
        f.engine.tick();
        assertEquals(1, f.store.all().stream().filter(r -> ReportRow.MONTHLY.equals(r.kind)).count());
        assertNull(f.engine.generateMonthly(Fixture.DOMAIN, "2026-11", "schedule", null));
        assertEquals("and the bucket got no stray object", 2, f.evidence.reports.size());
    }

    @Test
    public void aDownManagementServerCatchesUpWithinThreeDaysOnly() {
        Fixture f = new Fixture();
        f.clock.set("2026-12-03T05:00:00Z");
        f.engine.tick();
        assertEquals(1, f.store.all().size());
        Fixture g = new Fixture();
        g.clock.set("2026-12-05T05:00:00Z");
        g.engine.tick();
        assertTrue(g.store.all().isEmpty());
    }

    @Test
    public void aMonthlyReportOnDemandIsAnotherRowEachTimeAndTakesNoScheduleKey() {
        Fixture f = new Fixture();
        f.finish(f.run(f.job, "Verified", "2026-11-15T16:10:00Z", false, "dc01|HEALTHY", "sql01|HEALTHY"));
        ReportRow a = f.engine.generateMonthly(Fixture.DOMAIN, "2026-11", "manual", 3L);
        f.clock.set("2026-12-02T02:00:00Z");
        ReportRow b = f.engine.generateMonthly(Fixture.DOMAIN, "2026-11", "manual", 3L);
        assertNotEquals(a.id, b.id);
        assertNull(a.schedKey);
        assertEquals("a manual monthly report sends nothing by itself", ReportRow.HALO_NONE, f.store.find(a.id).haloNoteState);
        try {
            f.engine.generateMonthly(Fixture.DOMAIN, "2027-03", "manual", 3L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("has not started"));
        }
        try {
            f.engine.generateMonthly(Fixture.DOMAIN, "March", "manual", 3L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("YYYY-MM"));
        }
    }

    @Test
    public void theScheduledMonthlyNoteGoesOnlyToJobsThatWantAlways() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        Job always = f.job("weekly", "always", "web01");
        f.job.haloNotes = "on_failure";
        f.rl.saveJob(f.job);
        f.clock.set("2026-12-01T01:00:00Z");
        f.engine.tick();
        assertEquals(1, f.halo.intents.size());
        TicketIntent i = f.halo.intents.get(0);
        assertEquals("recoverylabs:" + always.uuid + ":2026-11", i.getDedupeKey());
        assertFalse(i.isCustomerVisible());
        assertTrue(f.halo.notes.get(0).contains("monthly") && f.halo.notes.get(0).contains("weekly"));
        ReportRow m = f.store.all().stream().filter(r -> ReportRow.MONTHLY.equals(r.kind)).findFirst().get();
        assertEquals(ReportRow.HALO_SENT, m.haloNoteState);
    }

    @Test
    public void aMonthlyReportWithNoAlwaysJobSaysNothingIsDue() {
        Fixture f = new Fixture();
        f.halo.mode = Mode.LIVE;
        f.clock.set("2026-12-01T01:00:00Z");
        f.engine.tick();
        ReportRow m = f.store.all().get(0);
        assertEquals(ReportRow.HALO_NONE, m.haloNoteState);
        assertTrue(m.haloNoteDetail.contains("not always"));
        assertTrue(f.halo.intents.isEmpty());
    }

    @Test
    public void aManualResendOfAMonthlyReportNotesEveryJobOfTheCustomer() {
        Fixture f = new Fixture();
        f.job("weekly", "on_failure", "web01");
        f.halo.mode = Mode.DRYRUN;
        ReportRow m = f.engine.generateMonthly(Fixture.DOMAIN, "2026-11", "manual", 1L);
        ReportRow sent = f.engine.sendToHalo(m.id);
        assertEquals(ReportRow.HALO_DRY_RUN, sent.haloNoteState);
        assertTrue(sent.haloNoteText.contains("[nightly]") && sent.haloNoteText.contains("[weekly]"));
    }

    // ---------------------------------------------------------------- show and keep

    @Test
    public void downloadChecksTheHashAndResolvesTheEvidenceLinks() {
        Fixture f = new Fixture();
        f.index.add("ev-shot", "runs/d/r/dc01/screenshot.png", "c1".repeat(32), 5000, null, null);
        Run r = f.run(f.job, "Verified", ENDED, false, "dc01|HEALTHY");
        RunRefHolder.screenshot(f, r, "ev-shot");
        ReportRow row = f.finish(r);
        ReportEngine.Download d = f.engine.download(f.store.find(row.id));
        assertFalse(d.content.contains("rl-evidence:"));
        assertTrue(d.content.contains("https://rgw.example.test/runs/d/r/dc01/screenshot.png?ttl=600"));
        assertEquals(row.sha256, d.sha256);
        assertTrue(d.url.startsWith("https://rgw.example.test/reports/dom-7/"));
        // without a public endpoint there are no links and no URL, but the page still shows
        f.evidence.publicEndpoint = false;
        ReportEngine.Download plain = f.engine.download(f.store.find(row.id));
        assertNull(plain.url);
        assertFalse(plain.content.contains("rl-evidence:"));
        assertTrue(plain.content.contains("href=\"#\""));
    }

    @Test
    public void aTamperedStoredReportIsRefusedLoudly() {
        Fixture f = new Fixture();
        ReportRow row = f.finish(f.run(f.job, "Verified", ENDED, false, "dc01|HEALTHY"));
        f.store.rows.get(row.id).body = f.store.rows.get(row.id).body.replace("Verified", "Totally fine");
        try {
            f.engine.download(f.store.find(row.id));
            fail();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("does not match its recorded hash"));
        }
    }

    @Test
    public void retentionRemovesOnlyTheReportRowAndItsOwnObject() {
        Fixture f = new Fixture();
        f.index.add("ev-shot", "runs/d/r/dc01/screenshot.png", "c1".repeat(32), 5000, null, null);
        Run old = f.run(f.job, "Verified", "2025-10-01T16:10:00Z", false, "dc01|HEALTHY");
        f.clock.set("2025-10-01T16:11:00Z");
        ReportRow oldRow = f.finish(old);
        f.clock.set("2026-12-02T01:00:00Z");
        ReportRow fresh = f.finish(f.run(f.job, "Verified", ENDED, false, "dc01|HEALTHY"));
        assertEquals(1, f.engine.purgeExpired(f.clock.instant()));
        assertNull(f.store.find(oldRow.id));
        assertNotNull(f.store.find(fresh.id));
        assertEquals("only the report's own object: never an artefact the report names", java.util.Collections.singletonList(oldRow.objectKey), f.evidence.purged);
        assertTrue(f.historyLines.stream().anyMatch(l -> l.contains("EXPIRED")));
        f.retentionDays = 0;
        assertEquals("zero days switches the purge off", 0, f.engine.purgeExpired(f.clock.instant()));
    }

    @Test
    public void theTimerPurgesExpiredReports() {
        Fixture f = new Fixture();
        f.finish(f.run(f.job, "Verified", "2026-12-14T16:10:00Z", false, "dc01|HEALTHY"));
        f.engine.tick();
        assertEquals("a report written today is kept", 1, f.store.all().size());
        f.clock.set("2028-01-20T01:00:00Z");
        f.engine.tick();
        assertTrue(f.store.all().isEmpty());
    }

    /** Lets a test point a run VM at a screenshot, which the run engine does in production. */
    static final class RunRefHolder {
        private RunRefHolder() {
        }

        static void screenshot(Fixture f, Run r, String evidenceId) {
            org.apache.cloudstack.recoverylabs.core.RlModel.RunVm v = f.rl.runVms(r.id).get(0);
            v.screenshotEvidenceId = evidenceId;
            f.rl.saveRunVm(v);
        }
    }
}
