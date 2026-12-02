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

import static org.apache.cloudstack.recoverylabs.Harness.vm;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Duration;
import java.util.List;

import org.apache.cloudstack.recoverylabs.Harness;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger;
import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;
import org.junit.Test;

/** The engine end to end over the in-memory store and scripted lane fakes (DESIGN 4). */
public class RunEngineTest {
    private static final String LDAP_DNS = "[{\"type\":\"ldap\"},{\"type\":\"dns\"}]";

    private static RunVm vmRow(Harness h, Run r, String name) {
        for (RunVm v : h.store.runVms(r.id)) {
            if (v.name.equals(name)) {
                return v;
            }
        }
        throw new AssertionError("no run vm " + name);
    }

    @Test
    public void twoGroupApplicationGroupIsVerifiedAndTornDown() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true, LDAP_DNS), vm("app", 2, true));
        Run r = h.runToEnd();

        assertEquals("DONE", r.phase);
        assertEquals("Verified", r.result);
        assertEquals("Completed", r.status);
        assertEquals("HEALTHY", vmRow(h, r, "dc").state);
        assertEquals("HEALTHY", vmRow(h, r, "app").state);
        // isolation is verified for both VMs before anything is powered on, and the DC boots before its dependent
        List<String> calls = h.driver.calls;
        assertTrue(calls.indexOf("verify dc") < calls.indexOf("powerOn dc"));
        assertTrue(calls.indexOf("verify app") < calls.indexOf("powerOn dc"));
        assertTrue(calls.indexOf("powerOn dc") < calls.indexOf("powerOn app"));
        assertTrue(h.verifier.ran.contains("ldap@dc") && h.verifier.ran.contains("dns@dc"));
        // evidence: one screenshot per healthy VM and a manifest whose hash is kept on the run
        assertEquals(2, h.collector.shots.size());
        assertTrue(h.evidence.keys.stream().anyMatch(k -> k.endsWith("manifest.json")));
        assertEquals(64, r.manifestSha256.length());
        // teardown: VM deleted, verifier destroyed, VLAN released, nothing left open
        assertTrue(calls.contains("teardown dc") && calls.contains("release 1100"));
        assertTrue(h.verifier.destroyed);
        assertTrue(h.store.openResources(r.id).isEmpty());
        assertEquals(1, h.finished.size());
        assertEquals("Verified", h.finished.get(0));
        assertTrue("a first run that passes is not news", h.alertsSent.isEmpty());
    }

    @Test
    public void failedRequiredCheckIsNotVerifiedAlertsOnceAndStillTakesAScreenshot() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true, LDAP_DNS), vm("app", 2, true));
        h.verifier.results.put("ldap", false);
        long t0 = h.clock.instant().getEpochSecond();
        Run r = h.runToEnd();

        assertEquals("Not verified", r.result);
        assertEquals("Completed", r.status);
        RunVm dc = vmRow(h, r, "dc");
        assertEquals("TIMED_OUT", dc.state);
        assertTrue(dc.error, dc.error.contains("ldap"));
        assertEquals("a BSOD screenshot is the best failure evidence: taken at timeout", 1, h.collector.shots.size());
        assertEquals("SKIPPED", vmRow(h, r, "app").state);
        assertFalse(h.driver.calls.contains("powerOn app"));
        assertTrue("the boot timeout is waited out", h.clock.instant().getEpochSecond() - t0 >= 15 * 60);
        assertEquals(1, h.alertsSent.size());
        assertTrue(h.alertSent("Not verified"));

        // the next failing run does not alert again; the first run that passes says so
        h.runToEnd();
        assertEquals(1, h.alertsSent.size());
        h.verifier.results.clear();
        h.runToEnd();
        assertEquals(2, h.alertsSent.size());
        assertTrue(h.alertsSent.get(1).startsWith("Recovered"));
    }

    @Test
    public void continuePolicyBootsLaterGroupsAfterAFailure() {
        Harness h = new Harness();
        h.seed("continue", vm("dc", 1, true, LDAP_DNS), vm("app", 2, true));
        h.verifier.results.put("ldap", false);
        Run r = h.runToEnd();
        assertEquals("HEALTHY", vmRow(h, r, "app").state);
        assertEquals("Not verified", r.result);
    }

    @Test
    public void failedOptionalCheckGivesWarningsNotAFailure() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("web", 1, true, "[{\"type\":\"heartbeat\"},{\"type\":\"http\",\"required\":false}]"));
        h.verifier.results.put("http", false);
        Run r = h.runToEnd();
        assertEquals("Verified with warnings", r.result);
        assertEquals("HEALTHY", vmRow(h, r, "web").state);
        assertEquals("Completed", r.status);
    }

    @Test
    public void staleBackupFailsTheVmWithoutRestoringIt() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.driver.rpTime = h.clock.instant().minus(Duration.ofHours(100));
        Run r = h.runToEnd();
        assertEquals("Not verified", r.result);
        RunVm dc = vmRow(h, r, "dc");
        assertTrue(dc.error, dc.error.contains("stale backup"));
        assertTrue(h.driver.calls.stream().noneMatch(c -> c.startsWith("start")));
        assertEquals(Long.valueOf(100 * 3600), dc.rpoAgeSec);
    }

    @Test
    public void aFailedRestoreIsReportedPerVm() {
        Harness h = new Harness();
        h.seed("continue", vm("dc", 1, true), vm("app", 2, true));
        h.driver.failRestoreOf = "app";
        Run r = h.runToEnd();
        assertEquals("HEALTHY", vmRow(h, r, "dc").state);
        RunVm app = vmRow(h, r, "app");
        assertEquals("UNHEALTHY", app.state);
        assertTrue(app.error.contains("disk read error"));
        assertEquals("Not verified", r.result);
    }

    @Test
    public void aVmWhoseIsolationIsNotVerifiedIsNeverPoweredOn() {
        Harness h = new Harness();
        h.seed("continue", vm("dc", 1, true));
        h.network.failVerifyFor = "dc";
        Run r = h.runToEnd();
        assertFalse(h.driver.calls.contains("powerOn dc"));
        assertTrue(vmRow(h, r, "dc").error.contains("isolation could not be verified"));
        assertEquals("Not verified", r.result);
    }

    @Test
    public void cancelMidRestoreStopsAndTearsDown() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.driver.pollsRunning = 1;
        Run queued = h.enqueue();
        h.driver.onPoll = () -> h.store.requestCancel(queued.id);
        h.engine.tick();
        Run r = h.run(queued.id);
        assertEquals("Cancelled", r.result);
        assertEquals("Cancelled rolls up to Completed", "Completed", r.status);
        assertTrue(h.driver.calls.contains("teardown dc"));
        assertTrue(h.driver.calls.contains("release 1100"));
        assertFalse(h.driver.calls.contains("powerOn dc"));
    }

    @Test
    public void deadlineForcesTeardown() {
        Harness h = new Harness();
        h.settings.runMaxMinutes = 20;
        h.settings.bootTimeoutMinutes = 120;
        h.seed("stop_dependents", vm("dc", 1, true, LDAP_DNS));
        h.verifier.results.put("ldap", false);
        Run r = h.runToEnd();
        assertEquals("Error", r.result);
        assertEquals("Failed", r.status);
        assertTrue(r.message, r.message.contains("deadline"));
        assertTrue(h.driver.calls.contains("release 1100"));
    }

    @Test
    public void failedTeardownIsInputRequiredWithTheVlanQuarantinedUntilAnAdminClearsIt() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.driver.failTeardown = true;
        h.reaper.succeed = false;
        Run r = h.runToEnd();

        assertEquals("Verified", r.result);
        assertTrue(r.teardownIncomplete);
        assertEquals("Input Required", r.status);
        assertTrue(h.driver.calls.contains("quarantine 1100"));
        assertFalse(h.driver.calls.contains("release 1100"));
        assertTrue(h.alertSent("teardown incomplete"));
        assertEquals("Verified (teardown incomplete)", h.finished.get(0));

        List<OrphanRef> orphans = h.orphans.list();
        assertEquals(2, orphans.size());
        OrphanRef vlan = orphans.stream().filter(o -> o.kind.equals("vlan_lease")).findFirst().get();
        OrphanRef vmOrphan = orphans.stream().filter(o -> o.kind.equals("pve_vm")).findFirst().get();
        try {
            h.orphans.purge(vlan.id, 1L);
            fail("the VLAN must stay quarantined while another leftover exists");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Clear the other leftovers"));
        }
        h.reaper.succeed = true;
        assertTrue(h.orphans.purge(vmOrphan.id, 1L));
        assertEquals("Input Required", h.run(r.id).status);
        assertTrue(h.orphans.purge(vlan.id, 1L));
        Run after = h.run(r.id);
        assertTrue(after.released);
        assertEquals("Input Required becomes Failed once an admin has released the leftovers (rev 2 note 1)", "Failed", after.status);
        assertTrue(h.driver.calls.contains("release 1100"));
        assertTrue(h.orphans.list().isEmpty());
    }

    @Test
    public void dryRunPlansAndStopsWithoutTouchingAnyLane() {
        Harness h = new Harness();
        h.settings.mode = "dryrun";
        h.seed("stop_dependents", vm("dc", 1, true));
        Run r = h.runToEnd();
        assertTrue(r.dryRun);
        assertEquals("Not verified", r.result);
        assertTrue(r.message, r.message.contains("dry run: nothing restored"));
        assertEquals("Completed", r.status);
        assertTrue(h.driver.calls.isEmpty());
        assertTrue(h.alertsSent.isEmpty());
    }

    @Test
    public void offModeRefusesToQueueAndADisabledJobOrAnActiveRunToo() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.settings.mode = "off";
        try {
            h.enqueue();
            fail();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("off"));
        }
        h.settings.mode = "live";
        h.enqueue();
        try {
            h.control.enqueue(h.job.id, Trigger.SCHEDULE, null, false, null);
            fail("one queued or running run per job");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("already queued"));
        }
    }

    @Test
    public void admissionQueuesTheSecondRunWithItsReasonAndAdmitsItWhenTheFirstEnds() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        Job second = new Job();
        second.name = "Customer B";
        second.domainId = 6;
        second.sourceId = h.source.id;
        second.labId = h.lab.id;
        h.store.insertJob(second);
        JobVm v = new JobVm();
        v.name = "dc";
        v.backupObjectRef = "obj-b";
        h.store.replaceJobVms(second.id, java.util.Collections.singletonList(v));

        h.deferExecution = true;
        Run first = h.enqueue();
        h.engine.tick();
        assertEquals("ADMITTED", h.run(first.id).phase);
        assertEquals(1, h.queuedTasks.size());

        Run queued = h.store.findRun(h.control.enqueue(second.id, Trigger.MANUAL, 1L, false, null).id);
        h.engine.tick();
        Run waiting = h.run(queued.id);
        assertEquals("QUEUED", waiting.phase);
        assertTrue(waiting.queueReason, waiting.queueReason.startsWith("Waiting"));
        assertEquals("In Progress", waiting.status);

        h.queuedTasks.remove(0).run();
        assertEquals("DONE", h.run(first.id).phase);
        h.engine.tick();
        assertEquals("ADMITTED", h.run(queued.id).phase);
        assertNull(h.run(queued.id).queueReason);
    }

    @Test
    public void aLabWithoutATargetLeavesTheRunQueuedAsInputRequired() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.lab.targetId = null;
        h.store.saveLab(h.lab);
        Run r = h.enqueue();
        h.engine.tick();
        Run q = h.run(r.id);
        assertEquals("QUEUED", q.phase);
        assertEquals("Input Required", q.status);
        assertTrue(q.queueReason, q.queueReason.startsWith("Input required"));
    }

    @Test
    public void recoveryAfterARestartRequeuesWhatNeverStartedAndTearsDownTheRest() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.deferExecution = true;
        Run admitted = h.enqueue();
        h.engine.tick();
        assertEquals("ADMITTED", h.run(admitted.id).phase);
        h.engine.recover();
        assertEquals("QUEUED", h.run(admitted.id).phase);

        // a run that died mid-flight: its resource rows are the cleanup list
        Job j2 = new Job();
        j2.name = "Customer C";
        j2.domainId = 7;
        j2.sourceId = h.source.id;
        j2.labId = h.lab.id;
        h.store.insertJob(j2);
        Run dead = new Run();
        dead.jobId = j2.id;
        dead.domainId = 7;
        dead.phase = "BOOT_GROUP";
        dead.msid = 7L;
        dead.vlan = 1105;
        dead.leaseUntil = h.clock.instant().minusSeconds(60);
        h.store.insertRun(dead);
        long vmRow = h.log.intend(new org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef(dead.id, dead.uuid, j2.id, 7, null, "manual", false),
                org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind.PVE_VM, "rl-9-dc");
        h.log.created(vmRow);
        long vlanRow = h.log.intend(new org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef(dead.id, dead.uuid, j2.id, 7, null, "manual", false),
                org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind.VLAN_LEASE, "run:" + dead.id);
        h.log.created(vlanRow);

        h.engine.recover();
        Run after = h.run(dead.id);
        assertEquals("DONE", after.phase);
        assertEquals("Error", after.result);
        assertTrue(after.message.contains("restarted"));
        assertTrue(h.reaper.deleted.contains("rl-9-dc"));
        assertTrue(h.driver.calls.contains("release 1105"));
        assertTrue(h.store.openResources(dead.id).isEmpty());
    }

    @Test
    public void aShutdownInterruptLeavesTheRunForTheNextStartToTearDown() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.driver.pollsRunning = 1;
        Run queued = h.enqueue();
        h.driver.onPoll = () -> Thread.currentThread().interrupt();
        try {
            h.engine.tick();
        } finally {
            Thread.interrupted();
        }
        Run r = h.run(queued.id);
        assertNotEquals("not closed while the server stops", "DONE", r.phase);
        assertFalse("no teardown under an interrupt", h.driver.calls.contains("teardown dc"));
        assertFalse(h.driver.calls.contains("quarantine 1100"));

        h.engine.recover();
        Run after = h.run(queued.id);
        assertEquals("DONE", after.phase);
        assertEquals("Error", after.result);
        assertTrue(after.message, after.message.contains("restarted"));
        assertTrue(h.driver.calls.contains("release 1100"));
    }

    @Test
    public void fileProofsPassFailAndAreReportedWhenUnavailable() {
        Harness h = new Harness();
        String evidence = "{\"screenshot\":true,\"files\":[{\"path\":\"C:/data/a.txt\",\"expect\":{\"min_size\":5,\"regex\":\"restored\"}},"
                + "{\"path\":\"C:/data/b.txt\"}]}";
        h.seed("stop_dependents", vm("dc", 1, true, "[{\"type\":\"heartbeat\"}]", evidence));
        h.collector.unavailable.put("C:/data/b.txt", "BitLocker");
        Run r = h.runToEnd();
        RunVm dc = vmRow(h, r, "dc");
        assertEquals("HEALTHY", dc.state);
        assertTrue(dc.warnings, dc.warnings.contains("file proof unavailable (BitLocker)"));
        assertEquals("Verified with warnings", r.result);
        assertNotNull(dc.fileEvidenceIds);
        assertEquals(1, dc.fileEvidenceIds.split(",").length);

        Harness bad = new Harness();
        bad.seed("stop_dependents", vm("dc", 1, true, "[{\"type\":\"heartbeat\"}]", "{\"files\":[{\"path\":\"C:/x\",\"expect\":{\"min_size\":1000}}]}"));
        Run r2 = bad.runToEnd();
        assertEquals("Not verified", r2.result);
        assertTrue(vmRow(bad, r2, "dc").error.contains("expected at least 1000"));
    }

    @Test
    public void anEvidenceStoreThatIsDownDowngradesToWarningsNotToAFailure() {
        Harness h = new Harness();
        h.seed("stop_dependents", vm("dc", 1, true));
        h.evidence.failPut = true;
        Run r = h.runToEnd();
        assertEquals("HEALTHY", vmRow(h, r, "dc").state);
        assertEquals("Verified with warnings", r.result);
        assertTrue(vmRow(h, r, "dc").warnings.contains("Screenshot unavailable"));
    }
}
