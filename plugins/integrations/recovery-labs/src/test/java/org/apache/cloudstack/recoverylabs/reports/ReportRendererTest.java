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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.reports.ReportData.Artefact;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Check;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Monthly;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Run;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Vm;
import org.junit.Test;

public class ReportRendererTest {
    private static Run sample() {
        Run r = new Run();
        r.uuid = "run-1111";
        r.customer = "Acme Pty Ltd";
        r.job = "nightly";
        r.lab = "lab-p3";
        r.trigger = "schedule";
        r.result = "Verified with warnings";
        r.started = Instant.parse("2026-12-02T16:00:00Z");
        r.ended = Instant.parse("2026-12-02T16:10:00Z");
        r.manifestSha256 = "ab".repeat(32);
        r.workerPyzSha256 = "9f".repeat(32);
        r.generated = Instant.parse("2026-12-02T16:10:05Z");
        Vm v = new Vm();
        v.name = "dc01";
        v.state = "HEALTHY";
        v.required = true;
        v.bootGroup = 1;
        v.restorePointTime = Instant.parse("2026-12-02T10:00:00Z");
        v.rpoAgeSec = 21600L;
        v.bootSeconds = 95;
        Check c = new Check();
        c.type = "ping";
        c.required = true;
        c.ran = true;
        c.passed = true;
        c.detail = "3 replies";
        c.millis = 412L;
        v.checks.add(c);
        Artefact shot = new Artefact();
        shot.id = "ev-shot";
        shot.found = true;
        shot.key = "runs/d/r/dc01/screenshot.png";
        shot.sha256 = "c1".repeat(32);
        v.screenshot = shot;
        Artefact f = new Artefact();
        f.id = "ev-file";
        f.found = true;
        f.key = "runs/d/r/dc01/file";
        f.sha256 = "d2".repeat(32);
        f.size = 2048;
        f.method = "offline mount (ntfs3)";
        f.path = "C:\\Windows\\win.ini";
        v.proofs.add(f);
        r.vms.add(v);
        return r;
    }

    @Test
    public void theRunReportHasEverySectionOfDesign81() {
        String html = ReportRenderer.run(sample());
        assertTrue("customer is the Halo name", html.contains("Acme Pty Ltd"));
        assertTrue(html.contains("nightly") && html.contains("lab-p3") && html.contains("schedule"));
        assertTrue("times are AWST", html.contains("2026-12-03 00:00:00 AWST") && html.contains("2026-12-03 00:10:00 AWST"));
        assertTrue("restore point and RPO age", html.contains("2026-12-02 18:00:00 AWST") && html.contains("6 h 00 min"));
        assertTrue("check with timing", html.contains("ping") && html.contains("412 ms") && html.contains("3 replies"));
        assertTrue("thumbnail links to the full size", html.contains("<a href=\"rl-evidence:ev-shot\"><img class=\"shot\""));
        assertTrue("file proof with hash and method", html.contains("d2".repeat(32)) && html.contains("offline mount (ntfs3)") && html.contains("C:\\Windows\\win.ini"));
        assertTrue("footer carries the manifest and the worker hashes", html.contains("ab".repeat(32)) && html.contains("9f".repeat(32)));
        assertTrue("print stylesheet", html.contains("@media print"));
        assertTrue(html.contains("Austin Cloud"));
        assertFalse("never the platform's own name", html.toLowerCase().contains("cloudstack"));
    }

    @Test
    public void everyValueIsEscaped() {
        Run r = sample();
        r.customer = "<script>alert(1)</script>";
        r.vms.get(0).name = "vm\"><img src=x onerror=alert(2)>";
        r.vms.get(0).error = "a & b";
        String html = ReportRenderer.run(r);
        assertFalse(html.contains("<script>alert"));
        assertFalse(html.contains("<img src=x"));
        assertTrue(html.contains("&lt;script&gt;") && html.contains("a &amp; b"));
    }

    @Test
    public void aMissingOrPurgedArtefactIsSaidSoAndGetsNoImage() {
        Run r = sample();
        r.vms.get(0).screenshot.found = false;
        r.vms.get(0).proofs.get(0).purged = true;
        String html = ReportRenderer.run(r);
        assertFalse(html.contains("<img"));
        assertTrue(html.contains("not available") && html.contains("removed at end of retention"));
    }

    @Test
    public void noEvidenceMeansTheFooterSaysSo() {
        Run r = sample();
        r.manifestSha256 = null;
        r.workerPyzSha256 = null;
        String html = ReportRenderer.run(r);
        assertTrue(html.contains("not recorded (no evidence was stored)") && html.contains("not recorded"));
    }

    @Test
    public void linksAreResolvedAtShowTimeAndTheStoredPageIsUntouched() {
        String html = ReportRenderer.run(sample());
        Set<String> ids = ReportRenderer.evidenceIds(html);
        assertEquals(2, ids.size());
        assertTrue(ids.contains("ev-shot") && ids.contains("ev-file"));
        String shown = ReportRenderer.resolveLinks(html, id -> "https://rgw.example.test/" + id + "?a=1&b=2");
        assertFalse(shown.contains("rl-evidence:"));
        assertTrue(shown.contains("href=\"https://rgw.example.test/ev-shot?a=1&amp;b=2\""));
        assertTrue(html.contains("rl-evidence:"));
        assertFalse("a link with no URL goes nowhere", ReportRenderer.resolveLinks(html, id -> null).contains("rl-evidence:"));
        assertTrue(ReportRenderer.resolveLinks(html, id -> null).contains("href=\"#\""));
    }

    @Test
    public void anIdWithSpecialCharactersSurvivesTheRoundTrip() {
        Run r = sample();
        r.vms.get(0).screenshot.id = "a\"b c&d";
        Set<String> ids = ReportRenderer.evidenceIds(ReportRenderer.run(r));
        assertTrue(ids.contains("a\"b c&d"));
    }

    @Test
    public void theMonthlyReportShowsRatesAndEachSectionOrSaysNone() {
        Monthly m = new Monthly();
        m.customer = "Acme Pty Ltd";
        m.period = "2026-11";
        m.periodStart = Periods.start("2026-11");
        m.periodEnd = Periods.end("2026-11");
        m.generated = Instant.parse("2026-12-01T01:00:00Z");
        m.runs = 4;
        m.verified = 2;
        m.warnings = 1;
        m.notVerified = 1;
        String html = ReportRenderer.monthly(m);
        assertTrue(html.contains("2026-11") && html.contains("75.0 %"));
        assertTrue(html.contains("2026-11-01 00:00:00 AWST"));
        assertTrue(html.contains("No VM was verified this month.") && html.contains("Every VM was verified at least once.") && html.contains("No restore point was too old."));
        assertTrue(html.contains("No verification job is failing"));
        assertFalse(html.toLowerCase().contains("cloudstack"));
        assertNull(new Monthly().passRate());
        assertTrue(ReportRenderer.monthly(new Monthly()).contains("no run reached a verdict"));
    }

    @Test
    public void ageAndSizeFormats() {
        assertEquals("6 h 00 min", ReportRenderer.age(21600L));
        assertEquals("12 min 03 s", ReportRenderer.age(723L));
        assertEquals("45 s", ReportRenderer.age(45L));
        assertEquals("", ReportRenderer.age(null));
        assertEquals("2.0 KiB", ReportRenderer.size(2048));
        assertEquals("17 B", ReportRenderer.size(17));
    }
}
