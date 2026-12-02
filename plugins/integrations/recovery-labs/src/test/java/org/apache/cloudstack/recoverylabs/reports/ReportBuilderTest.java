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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Monthly;
import org.junit.Test;

/** What the reports read from the run tables (DESIGN 8.1, 8.2). */
public class ReportBuilderTest {
    private static Fixture november() {
        Fixture f = new Fixture();
        List<JobVm> vms = new ArrayList<>();
        for (String n : new String[] {"dc01", "sql01", "app01"}) {
            JobVm v = new JobVm();
            v.name = n;
            vms.add(v);
        }
        f.rl.replaceJobVms(f.job.id, vms);
        // 5 Nov: everything but app01 comes up
        f.run(f.job, "Not verified", "2026-11-05T16:10:00Z", false, "dc01|HEALTHY", "sql01|HEALTHY", "app01|TIMED_OUT|no answer after 15 min");
        // 12 Nov: sql01's newest restore point is too old
        f.run(f.job, "Not verified", "2026-11-12T16:10:00Z", false, "dc01|HEALTHY", "sql01|UNHEALTHY|Failed (stale backup): the latest restore point is 90 h old", "app01|SKIPPED");
        f.run(f.job, "Cancelled", "2026-11-20T16:10:00Z", false, "dc01|PENDING");
        f.run(f.job, "Verified", "2026-11-22T16:10:00Z", true, "dc01|HEALTHY");
        f.run(f.job, "Error", "2026-11-25T16:10:00Z", false, "dc01|HEALTHY");
        f.run(f.job, "Verified", "2026-10-31T15:59:59Z", false, "dc01|HEALTHY");
        f.run(f.job, "Verified", "2026-11-30T16:00:00Z", false, "dc01|HEALTHY");
        return f;
    }

    @Test
    public void theMonthIsAwstAndDryRunsAndOtherMonthsAreNotCounted() {
        Fixture f = november();
        Monthly m = f.builder.monthly(Fixture.DOMAIN, "2026-11", f.clock.instant());
        assertEquals("the 31 Oct 23:59:59 AWST and 1 Dec 00:00 AWST runs are outside: " + m.runs, 4, m.runs);
        assertEquals(0, m.verified);
        assertEquals(2, m.notVerified);
        assertEquals(1, m.errors);
        assertEquals(1, m.cancelled);
        assertEquals("Acme Pty Ltd", m.customer);
        assertEquals("ACME", m.domain);
        assertEquals("cancelled runs are not judged", 0.0, m.passRate(), 0.0001);
    }

    @Test
    public void aVmThatCameUpHealthyCountsEvenWhenAnotherVmFailedTheRunButNotInAnErrorRun() {
        Fixture f = november();
        Monthly m = f.builder.monthly(Fixture.DOMAIN, "2026-11", f.clock.instant());
        assertEquals(2, m.latestVerified.size());
        ReportData.VerifiedVm dc = m.latestVerified.stream().filter(v -> v.vm.equals("dc01")).findFirst().get();
        assertEquals("dc01's latest healthy run is 12 Nov (25 Nov ended in Error)", Instant.parse("2026-11-12T16:10:00Z"), dc.verified);
        assertEquals(Long.valueOf(7200), dc.rpoAgeSec);
        assertNotNull(dc.restorePointTime);
        assertEquals("nightly", dc.job);
        ReportData.VerifiedVm sql = m.latestVerified.stream().filter(v -> v.vm.equals("sql01")).findFirst().get();
        assertEquals("sql01 was healthy only on 5 Nov", Instant.parse("2026-11-05T16:10:00Z"), sql.verified);
    }

    @Test
    public void neverVerifiedVmsAndStaleBackupsAreListedWithTheirReason() {
        Fixture f = november();
        Job idle = f.job("idle", "off", "web01");
        Job disabled = f.job("old", "off", "gone01");
        disabled.state = "Disabled";
        f.rl.saveJob(disabled);
        Monthly m = f.builder.monthly(Fixture.DOMAIN, "2026-11", f.clock.instant());
        assertEquals(2, m.neverVerified.size());
        ReportData.NeverVerified app = m.neverVerified.stream().filter(n -> n.vm.equals("app01")).findFirst().get();
        assertTrue(app.reason, app.reason.startsWith("SKIPPED"));
        ReportData.NeverVerified web = m.neverVerified.stream().filter(n -> n.vm.equals("web01")).findFirst().get();
        assertEquals("no run this month", web.reason);
        assertEquals("idle", web.job);
        assertEquals("a disabled job with no run is left out", 0, m.neverVerified.stream().filter(n -> n.vm.equals("gone01")).count());
        assertEquals(idle.name, web.job);
        assertEquals(1, m.stale.size());
        assertEquals("sql01", m.stale.get(0).vm);
        assertTrue(m.stale.get(0).reason.startsWith("Failed (stale backup)"));
    }

    @Test
    public void anOpenFailureIsTheLatestVerdictOfAJobAndClearsWhenItPasses() {
        Fixture f = november();
        Monthly m = f.builder.monthly(Fixture.DOMAIN, "2026-11", Instant.parse("2026-12-01T01:00:00Z"));
        // the newest non-cancelled run of the job is the 30 Nov 16:00Z Verified run, so nothing is open
        assertTrue(m.openFailures.isEmpty());
        Fixture g = new Fixture();
        g.run(g.job, "Verified", "2026-11-05T16:10:00Z", false, "dc01|HEALTHY");
        g.run(g.job, "Not verified", "2026-11-25T16:10:00Z", false, "dc01|UNHEALTHY|disk read error");
        g.run(g.job, "Cancelled", "2026-11-26T16:10:00Z", false, "dc01|PENDING");
        Monthly o = g.builder.monthly(Fixture.DOMAIN, "2026-11", Instant.parse("2026-12-01T01:00:00Z"));
        assertEquals(1, o.openFailures.size());
        assertEquals("Not verified", o.openFailures.get(0).result);
        assertEquals("nightly", o.openFailures.get(0).job);
    }

    @Test
    public void domainsForAreThoseWithAnEnabledJobOrARunInTheMonth() {
        Fixture f = new Fixture();
        Set<Long> d = f.builder.domainsFor("2026-11");
        assertEquals(1, d.size());
        assertTrue(d.contains(Fixture.DOMAIN));
        f.job.state = "Disabled";
        f.rl.saveJob(f.job);
        assertTrue("a disabled job with no run is no one", f.builder.domainsFor("2026-11").isEmpty());
        Run r = f.run(f.job, "Verified", "2026-11-05T16:10:00Z", false, "dc01|HEALTHY");
        assertNotNull(r);
        assertTrue("a run in the month brings the customer back", f.builder.domainsFor("2026-11").contains(Fixture.DOMAIN));
        assertTrue(f.builder.domainsFor("2026-09").isEmpty());
    }

    @Test
    public void aRunReadsChecksProofsAndNamesAndToleratesAnUnknownArtefact() {
        Fixture f = new Fixture();
        f.index.add("ev-file", "runs/d/r/dc01/f", "d2".repeat(32), 2048, "offline mount (ntfs3)", "C:\\x.txt");
        Run r = f.run(f.job, "Verified", "2026-12-02T16:10:00Z", false, "dc01|HEALTHY");
        RunVm v = f.rl.runVms(r.id).get(0);
        v.fileEvidenceIds = "ev-file, gone-1";
        v.screenshotEvidenceId = "gone-2";
        v.warnings = "Optional check http failed: status 503 password=hunter2";
        f.rl.saveRunVm(v);
        ReportData.Run d = f.builder.run(f.rl.findRun(r.id), "Verified", true, Instant.parse("2026-12-02T16:10:05Z"));
        assertEquals("Acme Pty Ltd", d.customer);
        assertEquals("nightly", d.job);
        assertEquals("lab-p3", d.lab);
        assertEquals("9f".repeat(32), d.workerPyzSha256);
        ReportData.Vm vm = d.vms.get(0);
        assertEquals(2, vm.checks.size());
        assertEquals(Long.valueOf(412), vm.checks.get(0).millis);
        assertEquals(2, vm.proofs.size());
        assertTrue(vm.proofs.get(0).found);
        assertEquals("offline mount (ntfs3)", vm.proofs.get(0).method);
        assertTrue("an artefact the index does not know is named, not dropped", !vm.proofs.get(1).found && "gone-1".equals(vm.proofs.get(1).id));
        assertTrue(!vm.screenshot.found);
        assertTrue("secrets never reach a report", !vm.warnings.contains("hunter2"));
        assertTrue(ReportBuilder.runSummary(d).startsWith("Verified: dc01 HEALTHY"));
    }

    @Test
    public void aBrokenChecksColumnIsNoted() {
        Fixture f = new Fixture();
        Run r = f.run(f.job, "Verified", "2026-12-02T16:10:00Z", false, "dc01|HEALTHY");
        RunVm v = f.rl.runVms(r.id).get(0);
        v.checksJson = "{not json";
        f.rl.saveRunVm(v);
        ReportData.Run d = f.builder.run(f.rl.findRun(r.id), "Verified", true, Instant.now());
        assertTrue(d.vms.get(0).warnings.contains("could not be read"));
        assertNull(d.vms.get(0).screenshot);
    }

    @Test
    public void theCustomerNameFallsBackFromHaloToDomainToId() {
        Fixture f = new Fixture();
        assertEquals("Acme Pty Ltd", f.builder.customer(42L, 7));
        assertEquals("ACME", f.builder.customer(null, 7));
        assertEquals("ACME", f.builder.customer(99L, 7));
        assertEquals("domain 8", f.builder.customer(null, 8));
    }
}
