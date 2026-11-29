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
package org.apache.cloudstack.halopsa.provisioning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;

import org.apache.cloudstack.halopsa.provisioning.ProvTestSupport.Rig;
import org.apache.cloudstack.halopsa.provisioning.ProvTestSupport.SimulatedCrash;
import org.apache.cloudstack.halopsa.provisioning.exec.ApproveOutcome;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderState;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.junit.Test;

public class OrderEngineTest {

    @org.junit.Before
    public void clearRigs() {
        Rig.ALL.clear();
    }

    /** Damian's naming rule: every ticket text and note an order writes into Halo says "Austin Cloud", never "CloudStack". */
    @org.junit.After
    public void nothingSaysCloudStackInHalo() {
        for (Rig r : Rig.ALL) {
            for (String n : r.rec.notes) {
                assertFalse(n, n.toLowerCase().contains("cloudstack"));
            }
            for (org.apache.cloudstack.halopsa.spi.HaloWriteIntent w : r.rec.writes) {
                assertFalse(w.getPayloadJson(), w.getPayloadJson().toLowerCase().contains("cloudstack"));
            }
        }
    }

    private static boolean has(List<String> l, String part) {
        for (String s : l) {
            if (s.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** A rig with the standard order planned and awaiting approval. */
    private static Rig planned() {
        Rig r = new Rig();
        r.standardOrder();
        r.engine.poll();
        assertEquals(OrderState.AWAITING_APPROVAL, r.order().state);
        return r;
    }

    private static Rig approved() {
        Rig r = planned();
        ApproveOutcome o = r.engine.approve(r.order().uuid, r.order().planRevision, 42L, false);
        assertTrue(o.message, o.started);
        assertEquals(OrderState.APPROVED, r.order().state);
        return r;
    }

    @Test
    public void anOrderWaitsUntilHaloApprovesThenIsPlannedAndKeepsItsRevision() {
        Rig r = new Rig();
        r.standardOrder();
        r.halo.quotes.put(50L, ProvTestSupport.quote(50, 3149, 100, 1));
        r.engine.poll();
        OrderRow o = r.order();
        assertEquals(OrderState.WAITING_HALO_APPROVAL, o.state);
        assertNull(o.planJson);
        assertTrue(o.statusNote, o.statusNote.contains("quote.approvalstate is 1"));

        r.halo.quotes.put(50L, ProvTestSupport.quote(50, 3149, 100, 2));
        r.halo.orders.get(100L).put("change_seq", 2);
        r.engine.poll();
        o = r.order();
        assertEquals(OrderState.AWAITING_APPROVAL, o.state);
        assertEquals(1, o.planRevision);
        assertEquals(Long.valueOf(7), o.ticketLinkId);
        assertTrue(has(r.rec.notes, "ready for approval"));
        assertEquals(3, r.store.lines(o.id).size());

        // nothing changed: the same plan, the same revision, no second ticket note
        int notes = r.rec.notes.size();
        r.engine.poll();
        assertEquals(1, r.order().planRevision);
        assertEquals(notes, r.rec.notes.size());

        // a changed sales order re-plans before approval
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 3, ProvTestSupport.line(1, 900, 3, "Cloud server", "name=web template=Ubuntu")));
        r.engine.poll();
        assertEquals(2, r.order().planRevision);
        assertEquals(OrderState.AWAITING_APPROVAL, r.order().state);
    }

    @Test
    public void ordersWithNothingToProvisionAreNeverTracked() {
        Rig r = new Rig();
        r.halo.orders.put(7L, ProvTestSupport.so(7, 3149, 0, 0, 1, ProvTestSupport.line(1, 700, 1, "Switch", "")));
        r.engine.poll();
        assertTrue(r.store.all().isEmpty());
        int reads = r.halo.reads;
        r.engine.poll();
        // the same change stamp is not read in detail again
        assertEquals(reads + 1, r.halo.reads);
    }

    @Test
    public void closedOrGoneInHaloCancelsBeforeApprovalButAnIncompleteScanDoesNot() {
        Rig r = planned();
        r.halo.incomplete = true;
        r.halo.orders.clear();
        r.engine.poll();
        assertEquals(OrderState.AWAITING_APPROVAL, r.order().state);
        r.halo.incomplete = false;
        r.engine.poll();
        assertEquals(OrderState.CANCELLED, r.order().state);

        Rig c = planned();
        c.halo.orders.get(100L).put("status", 8);
        c.engine.poll();
        assertEquals(OrderState.CANCELLED, c.order().state);
        assertTrue(has(c.rec.events, "HALO.ORDER.CANCEL"));
    }

    @Test
    public void approvingInDryRunModeOnlyValidates() {
        Rig r = planned();
        r.settings.mode = Mode.DRYRUN;
        ApproveOutcome o = r.engine.approve(r.order().uuid, -1, 42L, false);
        assertFalse(o.started);
        assertTrue(o.message, o.message.contains("nothing was created"));
        assertEquals(OrderState.AWAITING_APPROVAL, r.order().state);
        assertTrue(r.store.jobs(r.order().id).isEmpty());
        r.engine.advanceAll();
        assertEquals(0, r.cloud.deploySubmits);
        // validateonly does the same in live mode
        r.settings.mode = Mode.LIVE;
        assertFalse(r.engine.approve(r.order().uuid, -1, 42L, true).started);
        assertTrue(r.store.jobs(r.order().id).isEmpty());
    }

    @Test
    public void approvalRefusesAStalePlanAndAnOrderHaloNoLongerApproves() {
        Rig r = planned();
        try {
            r.engine.approve(r.order().uuid, 99, 42L, false);
            fail("a wrong revision must be refused");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("revision"));
        }
        // the environment changed since the plan was read: the fresh check refuses and stores the new plan
        r.cloud.problems.put("vm:web-1", java.util.Collections.singletonList("zone Western Australia is Disabled, not Enabled"));
        try {
            r.engine.approve(r.order().uuid, r.order().planRevision, 42L, false);
            fail("a changed plan must be refused");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("plan changed"));
        }
        assertEquals(OrderState.NEEDS_INPUT, r.order().state);
        assertTrue(r.order().needsInputJson.contains("Disabled"));
        r.cloud.problems.clear();
        r.halo.quotes.put(50L, ProvTestSupport.quote(50, 3149, 100, 1));
        r.engine.poll();
        assertEquals(OrderState.WAITING_HALO_APPROVAL, r.order().state);
        try {
            r.engine.approve(r.order().uuid, -1, 42L, false);
            fail("an unapproved order must be refused");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("PLANNED") || e.getMessage().contains("WAITING"));
        }
    }

    @Test
    public void aLiveApprovalDeploysEveryStepInOrderWritesBackAndCompletes() {
        Rig r = approved();
        r.run(12);
        OrderRow o = r.order();
        assertEquals(o.failureReason, OrderState.COMPLETE, o.state);
        assertEquals(2, r.cloud.deploySubmits);
        assertEquals(2, r.rec.ensured.size());
        assertTrue(has(r.rec.resolved, "Order complete"));
        assertTrue(has(r.rec.notes, "Deployed VM web-1"));
        assertTrue(has(r.rec.events, "HALO.ORDER.APPROVE"));
        assertEquals(2, r.rec.events.stream().filter(e -> e.startsWith("HALO.ORDER.STEP") && e.contains("submitted deploy")).count());
        assertTrue(r.cloud.log.get(0), r.cloud.log.get(0).contains("account=acme") && r.cloud.log.get(0).contains("network=net-acme-lan"));
        List<DeployJob> jobs = r.store.jobs(o.id);
        for (DeployJob j : jobs) {
            assertEquals(j.naturalKey + " " + j.error, DeployJob.SUCCEEDED, j.state);
        }
        assertEquals(Long.valueOf(42), o.approvedBy);
        assertTrue(has(r.rec.history, "Order complete"));
        assertEquals(1.0, r.rec.gauges.get("halopsa_orders{complete}"), 0.0);
    }

    @Test
    public void aStepIsNeverSubmittedTwiceAcrossARestartMidOrder() {
        Rig r = approved();
        r.cloud.crashAfterDeploySubmit = 1;
        try {
            r.engine.advanceAll();
            fail("the simulated crash must escape the engine");
        } catch (SimulatedCrash expected) {
            // the process is gone: only the store and CloudStack survive
        }
        OrderRow o = r.order();
        assertEquals(OrderState.EXECUTING, o.state);
        DeployJob first = r.store.jobs(o.id).stream().filter(j -> j.step.equals(DeployJob.DEPLOY_VM)).findFirst().get();
        assertEquals(DeployJob.RUNNING, first.state);
        assertNull("the job id was never stored", first.asyncJobId);
        assertEquals(1, r.cloud.deploySubmits);

        r.restart();
        r.engine.advanceAll();
        // the VM is still starting in CloudStack: the step waits, it does not submit again
        assertEquals(1, r.cloud.deploySubmits);
        assertEquals(DeployJob.RUNNING, r.store.jobs(o.id).stream().filter(j -> j.step.equals(DeployJob.DEPLOY_VM)).findFirst().get().state);
        r.run(12);
        assertEquals(OrderState.COMPLETE, r.order().state);
        assertEquals(2, r.cloud.deploySubmits);
        assertEquals(2, r.cloud.vms.size());
    }

    @Test
    public void aRestartWhileAJobIsPendingKeepsPollingTheSameJob() {
        Rig r = approved();
        r.engine.advanceAll();
        DeployJob first = r.store.jobs(r.order().id).stream().filter(j -> j.step.equals(DeployJob.DEPLOY_VM)).findFirst().get();
        assertNotNull(first.asyncJobId);
        r.restart();
        r.engine.advanceAll();
        r.engine.advanceAll();
        assertEquals(1, r.cloud.deploySubmits);
        assertEquals(first.asyncJobId, r.store.jobs(r.order().id).stream().filter(j -> j.step.equals(DeployJob.DEPLOY_VM)).findFirst().get().asyncJobId);
        r.run(12);
        assertEquals(OrderState.COMPLETE, r.order().state);
        assertEquals(2, r.cloud.deploySubmits);
    }

    @Test
    public void aCrashBeforeAnythingWasSubmittedJustSubmitsOnResume() {
        Rig r = approved();
        r.cloud.crashBeforeNextSubmit = true;
        try {
            r.engine.advanceAll();
            fail("the simulated crash must escape the engine");
        } catch (SimulatedCrash expected) {
            assertEquals(0, r.cloud.deploySubmits);
        }
        r.restart();
        r.run(12);
        assertEquals(OrderState.COMPLETE, r.order().state);
        assertEquals(2, r.cloud.vms.size());
    }

    @Test
    public void anUnstartedLeftoverWithTheOrderKeyIsRefusedNotDuplicated() {
        Rig r = approved();
        r.cloud.addVm("vm-orphan", "web-1", "Allocated", "so:100:line:1:vm:1");
        r.engine.advanceAll();
        OrderRow o = r.order();
        assertEquals(OrderState.FAILED, o.state);
        assertTrue(o.failureReason, o.failureReason.contains("never started"));
        assertEquals(0, r.cloud.deploySubmits);
        assertTrue(has(r.rec.notes, "waiting for an administrator"));
    }

    @Test
    public void aFailedDeployWaitsForAnAdministratorAndRetryResubmits() {
        Rig r = approved();
        r.cloud.failNextDeployJob = "Insufficient capacity";
        r.run(3);
        OrderRow o = r.order();
        assertEquals(OrderState.FAILED, o.state);
        assertTrue(o.failureReason, o.failureReason.contains("Insufficient capacity"));
        // the executor leaves a failed order alone
        r.run(3);
        assertEquals(OrderState.FAILED, r.order().state);
        assertEquals(1, r.cloud.deploySubmits);
        try {
            r.engine.retryStep(o.uuid, "no-such-step", 42L);
            fail("an unknown step must be refused");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("no failed step"));
        }
        r.engine.retryStep(o.uuid, null, 42L);
        assertEquals(OrderState.EXECUTING, r.order().state);
        r.run(14);
        assertEquals(r.order().failureReason, OrderState.COMPLETE, r.order().state);
        assertEquals(3, r.cloud.deploySubmits);
        assertTrue(has(r.rec.events, "HALO.ORDER.RETRY"));
    }

    @Test
    public void aRetryReadsAJobThatFinishedAfterTheTimeoutInsteadOfSubmittingAgain() {
        Rig r = approved();
        r.settings.timeout = 60;
        r.engine.advanceAll();
        r.clock.now = r.clock.now.plusSeconds(120);
        r.engine.advanceAll();
        assertEquals(OrderState.FAILED, r.order().state);
        assertTrue(r.order().failureReason, r.order().failureReason.contains("still pending"));
        r.cloud.completeJobs();
        r.engine.retryStep(r.order().uuid, null, 42L);
        r.run(14);
        assertEquals(OrderState.COMPLETE, r.order().state);
        assertEquals("the late job was adopted, not repeated", 2, r.cloud.deploySubmits);
    }

    @Test
    public void rollbackDestroysOnlyTheVmsThisOrderMadeAndLeavesTheAccountAlone() {
        Rig r = approved();
        r.cloud.addVm("vm-other", "other", "Running", null);
        r.run(1);
        r.cloud.completeJobs();
        r.cloud.failNextDeployJob = "Insufficient capacity";
        r.run(3);
        assertEquals(OrderState.FAILED, r.order().state);
        r.engine.rollback(r.order().uuid, 42L);
        assertEquals(OrderState.ROLLING_BACK, r.order().state);
        r.run(6);
        assertEquals(OrderState.ROLLED_BACK, r.order().state);
        // vm 1 was running and is destroyed; vm 2 had already failed into Error, so there is nothing of it to remove
        assertEquals(1, r.cloud.destroyed.size());
        assertFalse(r.cloud.destroyed.contains("vm-other"));
        assertEquals("Running", r.cloud.vms.get("vm-other").state);
        assertTrue(r.cloud.accounts.stream().anyMatch(a -> a.name.equals("acme")));
        assertTrue(has(r.rec.events, "HALO.ORDER.ROLLBACK"));
        try {
            r.engine.retryStep(r.order().uuid, null, 42L);
            fail("a rolled back order cannot be retried");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("ROLLED_BACK"));
        }
    }

    @Test
    public void aNewClientGetsItsDomainAccountMappingLimitsNetworkAndVm() {
        Rig r = new Rig();
        r.settings.headroom = 100;
        r.halo.orders.put(101L, ProvTestSupport.so(101, 5000, 0, 51, 1, ProvTestSupport.line(1, 901, 1, "Network", "name=lan"),
                ProvTestSupport.line(2, 900, 1, "Cloud server", "name=web template=Ubuntu")));
        r.halo.quotes.put(51L, ProvTestSupport.quote(51, 5000, 101, 2));
        r.engine.poll();
        OrderRow o = r.store.findBySo(101);
        assertEquals(OrderState.AWAITING_APPROVAL, o.state);
        r.engine.approve(o.uuid, o.planRevision, 42L, false);
        r.run(14);
        o = r.store.findBySo(101);
        assertEquals(o.failureReason, OrderState.COMPLETE, o.state);
        assertTrue(r.cloud.log.toString(), r.cloud.log.get(0).startsWith("createDomain BrandNewPtyLtd"));
        assertTrue(r.cloud.log.get(1).startsWith("createAccount BrandNewPtyLtd"));
        assertTrue(r.mappings.forClient(5000, null).size() == 1);
        assertEquals(Long.valueOf(2), r.cloud.limits.get("BrandNewPtyLtd:0"));
        assertTrue(r.cloud.log.get(2).startsWith("network lan account=BrandNewPtyLtd"));
        assertTrue(r.cloud.log.get(3).contains("deploy web account=BrandNewPtyLtd") && r.cloud.log.get(3).contains("network=net-lan"));
    }

    @Test
    public void halopsaStatusWritebackGoesThroughTheWriterAndAFailedStartStatusDoesNotStopTheDeploy() {
        Rig r = planned();
        r.settings.soWriteback = true;
        r.engine.poll();
        r.engine.approve(r.order().uuid, -1, 42L, false);
        // the start status is refused by the writer (feature off): the deployment carries on
        r.rec.writeState = OutboxState.rejected;
        r.engine.advanceAll();
        r.rec.writeState = OutboxState.dry_run;
        r.run(12);
        assertEquals(r.order().failureReason, OrderState.COMPLETE, r.order().state);
        assertEquals(2, r.rec.writes.size());
        assertEquals("so:100:4", r.rec.writes.get(0).getNaturalKey());
        assertEquals("[{\"id\":100,\"status\":4}]", r.rec.writes.get(0).getPayloadJson());
        assertEquals("so:100:7", r.rec.writes.get(1).getNaturalKey());
        assertEquals(DeployJob.SKIPPED, r.store.jobs(r.order().id).stream().filter(j -> j.naturalKey.endsWith("inprogress")).findFirst().get().state);
    }

    @Test
    public void aHaloChangeAfterApprovalRaisesAnAlertAndLeavesThePlanAlone() {
        Rig r = approved();
        String plan = r.order().planJson;
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 9, ProvTestSupport.line(1, 900, 5, "Cloud server", "name=web template=Ubuntu")));
        r.engine.poll();
        assertEquals(plan, r.order().planJson);
        assertEquals(Long.valueOf(9), r.order().changeSeq);
        assertTrue(r.rec.alerts.toString(), has(r.rec.alerts, "order:100:change:9 FAULT"));
        assertTrue(has(r.rec.notes, "changed in Halo after approval"));
        r.engine.poll();
        assertEquals("one alert per change, not per poll", 1, r.rec.alerts.stream().filter(a -> a.contains("order:100:change:9 FAULT")).count());
    }

    @Test
    public void ordersNeedingAnAdministratorRaiseAnAlertOnlyAfterTheFirstCycle() {
        Rig r = new Rig();
        r.standardOrder();
        r.engine.poll();
        // first evaluation after start: recorded silently by the alert service, so no OK pre-seed
        assertFalse(r.rec.alerts.toString(), has(r.rec.alerts, "order:100:attention OK Order 100"));
        r.halo.orders.put(101L, ProvTestSupport.so(101, 3149, 0, 51, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "")));
        r.halo.quotes.put(51L, ProvTestSupport.quote(51, 3149, 101, 2));
        r.engine.poll();
        assertTrue(r.rec.alerts.toString(), has(r.rec.alerts, "order:101:attention OK Order 101"));
        assertTrue(has(r.rec.alerts, "order:101:attention FAULT HaloPSA order 101 is needs input"));
    }

    @Test
    public void needsInputIsFilledWithUpdatePlanAndTheRevisionGuardsIt() {
        Rig r = new Rig();
        r.halo.orders.put(100L, ProvTestSupport.so(100, 3149, 0, 50, 1, ProvTestSupport.line(1, 900, 1, "Cloud server", "template=Ubuntu")));
        r.halo.quotes.put(50L, ProvTestSupport.quote(50, 3149, 100, 2));
        r.engine.poll();
        OrderRow o = r.order();
        assertEquals(OrderState.NEEDS_INPUT, o.state);
        assertTrue(o.needsInputJson.contains("lines.1.name"));
        try {
            r.engine.updatePlan(o.uuid, o.planRevision + 1, "{\"lines\":{\"1\":{\"name\":\"web\"}}}", 42L);
            fail("a wrong revision must be refused");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("read it again"));
        }
        o = r.engine.updatePlan(o.uuid, o.planRevision, "{\"lines\":{\"1\":{\"name\":\"web\"}}}", 42L);
        assertEquals(OrderState.AWAITING_APPROVAL, o.state);
        assertNull(o.needsInputJson);
        assertTrue(OrderPlan.fromJson(o.planJson).steps.stream().anyMatch(s -> "web".equals(s.params.get("name"))));
        // and the input survives a re-plan
        r.engine.poll();
        assertTrue(OrderPlan.fromJson(r.order().planJson).steps.stream().anyMatch(s -> "web".equals(s.params.get("name"))));
    }

    @Test
    public void theLifecycleScanRecordsADestroyOrAScaleOnTheOrderAndTellsTheAssetsLane() {
        Rig r = approved();
        r.run(12);
        assertEquals(OrderState.COMPLETE, r.order().state);
        assertEquals(0, r.engine.lifecycleScan());
        String vm1 = r.store.jobs(r.order().id).stream().filter(j -> j.naturalKey.equals("so:100:line:1:vm:1")).findFirst().get().resultUuid;
        String vm2 = r.store.jobs(r.order().id).stream().filter(j -> j.naturalKey.equals("so:100:line:1:vm:2")).findFirst().get().resultUuid;
        r.cloud.vms.get(vm1).state = "Destroyed";
        r.cloud.vms.get(vm2).cpu = 8;
        assertEquals(2, r.engine.lifecycleScan());
        assertTrue(r.rec.history.toString(), has(r.rec.history, "state Running to Destroyed"));
        assertTrue(has(r.rec.history, "size 2 vCPU/4096 MB to 8 vCPU/4096 MB"));
        assertEquals(2, r.rec.dirty.size());
        assertEquals(0, r.engine.lifecycleScan());
    }

    @Test
    public void withoutTheAssetsAndTicketsLanesTheOrderStillCompletes() {
        Rig r = approved();
        r.rec.assetsAvailable = false;
        r.rec.ticketsAvailable = false;
        r.run(12);
        assertEquals(r.order().failureReason, OrderState.COMPLETE, r.order().state);
        assertTrue(r.rec.ensured.isEmpty());
        assertTrue(r.store.jobs(r.order().id).stream().anyMatch(j -> j.step.equals(DeployJob.ENSURE_ASSET) && j.state.equals(DeployJob.SKIPPED)));
    }
}
