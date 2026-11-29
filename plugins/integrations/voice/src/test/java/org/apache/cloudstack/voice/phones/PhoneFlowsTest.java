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
package org.apache.cloudstack.voice.phones;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.function.Supplier;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.FakePbx;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.MemStore;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.MutableClock;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.RecHistory;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.RecJobs;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.junit.Before;
import org.junit.Test;

/** The deskphone actions against a stateful fake PSE: what is sent and in which order, what is recorded, and what a dry run does not touch. */
public class PhoneFlowsTest {
    private static final long A = 1;
    private static final long B = 2;
    private static final String MAC = "805EC0112233";

    private FakePbx pbxA;
    private FakePbx pbxB;
    private MemStore store;
    private RecJobs jobs;
    private RecHistory history;
    private MutableClock clock;
    private LimitService limits;
    private WriteGuard guard;
    private int timeoutSeconds;

    @Before
    public void setUp() {
        pbxA = new FakePbx().ext("201", 11).ext("202", 12).phone(7, "80:5E:C0:11:22:33", "SIP-T46U", "201", "Registered");
        pbxB = new FakePbx().ext("301", 21);
        store = new MemStore();
        clock = new MutableClock();
        jobs = new RecJobs(Mode.LIVE, store, clock);
        history = new RecHistory();
        limits = mock(LimitService.class);
        when(limits.checkedCreate(anyLong(), any(LimitType.class), anyLong(), any())).thenAnswer(i -> ((Supplier<?>) i.getArgument(3)).get());
        timeoutSeconds = 0;
        live();
        PhoneRow p = new PhoneRow();
        p.uuid = "phone-1";
        p.mac = MAC;
        p.model = "SIP-T46U";
        p.pbxId = A;
        p.pbxPhoneId = 7L;
        p.extNumber = "201";
        p.regStatus = "Registered";
        p.firstSeen = clock.instant();
        store.insert(p);
    }

    private void live() {
        guard = mock(WriteGuard.class);
        when(guard.check(any(Area.class), anyCollection())).thenReturn(WriteGuard.Verdict.SEND);
        when(guard.mode(Area.PHONES)).thenReturn(Mode.LIVE);
    }

    private void dryrun() {
        guard = mock(WriteGuard.class);
        when(guard.check(any(Area.class), anyCollection())).thenReturn(WriteGuard.Verdict.RECORD_ONLY);
        when(guard.mode(Area.PHONES)).thenReturn(Mode.DRYRUN);
    }

    private PhoneFlows flows() {
        return new PhoneFlows(store, id -> (id == A ? pbxA : pbxB).api(), id -> 10L, guard, jobs, history, limits, clock, () -> 30, () -> timeoutSeconds, ms -> clock.now = clock.now.plusMillis(ms));
    }

    private static void assertRefused(Runnable r, String contains) {
        try {
            r.run();
            fail("expected a refusal containing: " + contains);
        } catch (ServerApiException e) {
            assertTrue(e.getDescription(), e.getDescription().contains(contains));
        }
    }

    // ---------------------------------------------------------------- add

    @Test
    public void addSendsBatchcreateWithTheTemplateAndMethodAndStoresThePhone() {
        pbxB.phones.clear();
        flows().add(B, "80:5e:c0:aa:bb:cc", "sip-t46u", "301", null, null, 5L);
        assertEquals(1, pbxB.writes.size());
        assertTrue(pbxB.writes.get(0), pbxB.writes.get(0).startsWith("phone/batchcreate "));
        assertTrue(pbxB.writes.get(0), pbxB.writes.get(0).contains("\"vendor\":\"Yealink\"") && pbxB.writes.get(0).contains("\"model\":\"SIP-T46U\"")
                && pbxB.writes.get(0).contains("\"template_name\":\"YSDP_YealinkT4\"") && pbxB.writes.get(0).contains("\"provisioning_method\":\"rps\"")
                && pbxB.writes.get(0).contains("\"mac\":\"805EC0AABBCC\"") && pbxB.writes.get(0).contains("\"ext_id\":21"));
        PhoneRow p = store.byMac("805EC0AABBCC");
        assertEquals("301", p.extNumber);
        assertEquals(Long.valueOf(B), p.pbxId);
        assertEquals("rps", p.method);
        assertEquals(PhoneRow.ACTIVE, p.state);
        assertEquals(JobState.COMPLETED, jobs.last().state);
        assertTrue(history.has(PhoneFlows.EVENT_ADD));
        verify(limits).checkedCreate(anyLong(), any(LimitType.class), anyLong(), any());
    }

    @Test
    public void addRefusesWhenThePbxDoesNotOfferRpsAndWritesNothing() {
        // the live lab PBX offered only pnp and dhcp for a T46U
        pbxB.methods = java.util.List.of("pnp", "dhcp");
        assertRefused(() -> flows().add(B, "805EC0AABBCC", "SIP-T46U", "301", "rps", null, 5L), "does not offer rps provisioning");
        assertEquals(0, pbxB.writeCount());
        assertEquals(JobState.FAILED, jobs.last().state);
        assertNull(store.byMac("805EC0AABBCC"));
    }

    @Test
    public void addRefusesAModelTheMacOrAnExtensionTheBoxDoesNotKnow() {
        assertRefused(() -> flows().add(B, "805EC0AABBCC", "SIP-X99", "301", null, null, 5L), "does not list the model");
        assertRefused(() -> flows().add(B, "805EC0AABBCC", "SIP-T46U", "999", null, null, 5L), "Extension 999 does not exist");
        assertRefused(() -> flows().add(B, "not-a-mac", "SIP-T46U", "301", null, null, 5L), "Not a MAC address");
        assertRefused(() -> flows().add(B, "805EC0AABBCC", "SIP-T46U", "301", "pnp", null, 5L), "rps or rps_fqdn");
        assertRefused(() -> flows().add(A, MAC, "SIP-T46U", "201", null, null, 5L), "already on a PBX");
        assertEquals(0, pbxB.writeCount());
    }

    @Test
    public void addDryRunReadsButSendsNothingAndStoresNothing() {
        dryrun();
        String msg = flows().add(B, "805EC0AABBCC", "SIP-T46U", "301", null, null, 5L).message;
        assertTrue(msg, msg.startsWith("Dry run"));
        assertEquals(0, pbxB.writeCount());
        assertNull(store.byMac("805EC0AABBCC"));
        assertTrue(jobs.last().steps.stream().anyMatch(s -> s.startsWith("phone/batchcreate: dryrun, not sent: ") && s.contains("805EC0AABBCC")));
        assertEquals(JobState.COMPLETED, jobs.last().state);
        assertEquals(Mode.DRYRUN, jobs.last().mode);
    }

    @Test
    public void aVendorFailureFailsTheJobWithTheRpsHint() {
        pbxB.failing.add("phone/batchcreate");
        try {
            flows().add(B, "805EC0AABBCC", "SIP-T46U", "301", null, null, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription(), e.getDescription().contains("PBX error 10009") && e.getDescription().contains("release it in YMCS"));
        }
        assertEquals(JobState.FAILED, jobs.last().state);
        assertNull(store.byMac("805EC0AABBCC"));
    }

    // ---------------------------------------------------------------- same PBX

    @Test
    public void changeExtensionUpdatesReprovisionsAndOptionallyReboots() {
        flows().changeExtension(store.byUuid("phone-1"), "202", true, 5L);
        assertEquals(3, pbxA.writes.size());
        assertTrue(pbxA.writes.get(0).startsWith("phone/batchupdate ") && pbxA.writes.get(0).contains("\"ext_id\":12"));
        assertTrue(pbxA.writes.get(1).startsWith("phone/batchreprovision "));
        assertTrue(pbxA.writes.get(2).startsWith("phone/batchreboot "));
        assertEquals("202", store.byUuid("phone-1").extNumber);
        assertTrue(history.has(PhoneFlows.EVENT_UPDATE));
        assertRefused(() -> flows().changeExtension(store.byUuid("phone-1"), "202", false, 5L), "already on extension 202");
    }

    @Test
    public void changeExtensionNeverRebootsUnlessAsked() {
        flows().changeExtension(store.byUuid("phone-1"), "202", false, 5L);
        assertFalse(pbxA.wrote("phone/batchreboot"));
    }

    @Test
    public void rebootReprovisionAndRemove() {
        flows().reboot(store.byUuid("phone-1"), 5L);
        flows().reprovision(store.byUuid("phone-1"), 5L);
        assertTrue(pbxA.writes.get(0).startsWith("phone/batchreboot ") && pbxA.writes.get(1).startsWith("phone/batchreprovision "));
        assertRefused(() -> flows().remove(store.byUuid("phone-1"), "805EC0000000", 5L), "Type the phone's MAC");
        assertEquals(2, pbxA.writeCount());
        flows().remove(store.byUuid("phone-1"), "80:5E:C0:11:22:33", 5L);
        assertTrue(pbxA.wrote("phone/batchdelete"));
        assertEquals(PhoneRow.REMOVED, store.byUuid("phone-1").state);
        assertNotNull(store.byUuid("phone-1").removed);
        assertRefused(() -> flows().reboot(store.byUuid("phone-1"), 5L), "Phone not found");
    }

    @Test
    public void dryRunRebootSendsNothing() {
        dryrun();
        flows().reboot(store.byUuid("phone-1"), 5L);
        assertEquals(0, pbxA.writeCount());
    }

    // ---------------------------------------------------------------- move

    @Test
    public void moveFollowsTheDocumentedOrderAndCompletesWhenTheNewPbxShowsRegistered() {
        pbxB.registerOnCreate = true;
        flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L);
        assertEquals("reboot via the old PBX, then delete there", 2, pbxA.writes.size());
        assertTrue(pbxA.writes.get(0).startsWith("phone/batchreboot ") && pbxA.writes.get(1).startsWith("phone/batchdelete "));
        assertEquals(1, pbxB.writes.size());
        assertTrue(pbxB.writes.get(0).startsWith("phone/batchcreate ") && pbxB.writes.get(0).contains("\"provisioning_method\":\"rps\""));
        PhoneRow p = store.byUuid("phone-1");
        assertEquals(Long.valueOf(B), p.pbxId);
        assertEquals("301", p.extNumber);
        assertEquals("Registered", p.regStatus);
        assertEquals(JobState.COMPLETED, jobs.last().state);
        assertTrue(history.has(PhoneFlows.EVENT_MOVE));
    }

    @Test
    public void moveWaitsThenLeavesTheJobRunningWithThePowerCycleAdviceAndTheRefresherFinishesIt() {
        timeoutSeconds = 40;
        String msg = flows().move(store.byUuid("phone-1"), B, "301", null, false, 5L).message;
        assertTrue(msg, msg.contains("power-cycle"));
        assertFalse("reboot was switched off", pbxA.wrote("phone/batchreboot"));
        assertEquals("the job is still Running, not failed", JobState.RUNNING, jobs.last().state);
        // the phone appears on B later
        pbxB.phones.get(0).put("assigned_ext_status", "Registered");
        flows().refreshMove(jobs.last().uuid);
        assertEquals(JobState.COMPLETED, jobs.last().state);
        assertEquals("Registered", store.byUuid("phone-1").regStatus);
    }

    @Test
    public void aMoveThatNeverRegistersEndsTimedOutAfterTheWaitAndStillCompletesIfThePhoneAppearsLater() {
        flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L);
        String job = jobs.last().uuid;
        flows().refreshMove(job);
        assertEquals("inside the 30 minutes", JobState.RUNNING, jobs.last().state);
        clock.now = clock.now.plus(Duration.ofMinutes(31));
        flows().refreshMove(job);
        assertEquals(JobState.TIMED_OUT, jobs.last().state);
        assertTrue(jobs.last().error, jobs.last().error.contains("power-cycle") && jobs.last().error.contains("factory-reset"));
        // the user power-cycles it and it registers: the job completes
        pbxB.phones.get(0).put("assigned_ext_status", "Registered");
        flows().refreshMove(job);
        assertEquals(JobState.COMPLETED, jobs.last().state);
    }

    @Test
    public void theInventoryPollSettlesAPendingMoveWithoutAnotherPbxCall() {
        flows().move(store.byUuid("phone-1"), B, "301", null, false, 5L);
        PhoneRow p = store.byUuid("phone-1");
        p.regStatus = "Registered";
        store.update(p);
        long before = pbxB.allCalls.size();
        flows().settleMoves(B);
        assertEquals(JobState.COMPLETED, jobs.last().state);
        assertEquals(before, pbxB.allCalls.size());
    }

    @Test
    public void moveRefusesBeforeTouchingAnythingWhenTheTargetCannotTakeThePhone() {
        pbxB.models = java.util.List.of("CP920");
        assertRefused(() -> flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L), "cannot take this phone");
        pbxB.models = java.util.List.of("SIP-T46U");
        pbxB.methods = java.util.List.of("pnp");
        assertRefused(() -> flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L), "does not offer rps");
        pbxB.methods = java.util.List.of("pnp", "rps");
        assertRefused(() -> flows().move(store.byUuid("phone-1"), B, "999", "rps", true, 5L), "Extension 999 does not exist");
        assertRefused(() -> flows().move(store.byUuid("phone-1"), A, "202", null, true, 5L), "already on that PBX");
        assertEquals(0, pbxA.writeCount());
        assertEquals(0, pbxB.writeCount());
        assertEquals(1, pbxA.phones.size());
    }

    @Test
    public void aFailedCreateOnTheNewPbxLeavesThePhoneOnNoPbxAndSaysSo() {
        pbxB.failing.add("phone/batchcreate");
        try {
            flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription(), e.getDescription().contains("removed from the old PBX") && e.getDescription().contains("Add to PBX"));
        }
        assertNull(store.byUuid("phone-1").pbxId);
        assertEquals(JobState.FAILED, jobs.last().state);
        assertRefused(() -> flows().reboot(store.byUuid("phone-1"), 5L), "not on a PBX");
    }

    @Test
    public void aRebootThatFailsOnTheOldPbxDoesNotStopTheMove() {
        pbxA.failing.add("phone/batchreboot");
        flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L);
        assertTrue(pbxA.wrote("phone/batchdelete"));
        assertTrue(pbxB.wrote("phone/batchcreate"));
        assertTrue(jobs.last().steps.stream().anyMatch(s -> s.contains("batchreboot") && s.contains("failed, continuing")));
    }

    @Test
    public void aMoveToAnotherDomainChecksThatDomainsPhoneLimit() {
        PhoneFlows f = new PhoneFlows(store, id -> (id == A ? pbxA : pbxB).api(), id -> id == A ? 10L : 20L, guard, jobs, history, limits, clock, () -> 30, () -> 0, ms -> { });
        f.move(store.byUuid("phone-1"), B, "301", null, false, 5L);
        verify(limits).check(20L, LimitType.PHONES, 1);
    }

    @Test
    public void dryRunMoveSendsNothingToEitherPbx() {
        dryrun();
        flows().move(store.byUuid("phone-1"), B, "301", null, true, 5L);
        assertEquals(0, pbxA.writeCount());
        assertEquals(0, pbxB.writeCount());
        assertEquals(Long.valueOf(A), store.byUuid("phone-1").pbxId);
        assertEquals(JobState.COMPLETED, jobs.last().state);
        verify(limits, never()).checkedCreate(anyLong(), any(LimitType.class), anyLong(), any());
    }
}
