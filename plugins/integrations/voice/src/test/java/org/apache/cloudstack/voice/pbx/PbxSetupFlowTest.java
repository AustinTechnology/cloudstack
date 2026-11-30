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
package org.apache.cloudstack.voice.pbx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;

import org.apache.cloudstack.voice.pbx.PbxFakes.Clock;
import org.apache.cloudstack.voice.pbx.PbxFakes.Guard;
import org.apache.cloudstack.voice.pbx.PbxFakes.History;
import org.apache.cloudstack.voice.pbx.PbxFakes.Jobs;
import org.apache.cloudstack.voice.pbx.PbxFakes.Pse;
import org.apache.cloudstack.voice.pbx.PbxFakes.Repo;
import org.apache.cloudstack.voice.pbx.PbxFakes.Vms;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.cloudstack.voice.spi.VoiceTrunkService;
import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

/** The setup and configure steps over in-memory fakes: secrets, resume, dry run, idempotence, the lockout rule and the refusals. */
public class PbxSetupFlowTest {
    private static final long DOMAIN = 42;
    private static final String CODE = "8E4D-KSCR-IWCH-RKPT-6AMI";

    private Repo repo;
    private Pse pse;
    private Vms vms;
    private Jobs jobs;
    private History history;
    private Guard guard;
    private Clock clock;
    private VoiceTrunkService trunks;
    private VoiceNumberService numbers;
    private PbxSetupFlow flow;
    private PbxRow pbx;
    private final TrunkRef newTrunk = trunkRef(5, "76778");

    private static TrunkRef trunkRef(long id, String sipUser) {
        TrunkRef t = new TrunkRef();
        t.id = id;
        t.uuid = "trunk-" + id;
        t.sipUser = sipUser;
        t.alias = "Reception PBX";
        t.domainId = DOMAIN;
        return t;
    }

    @Before
    public void setUp() {
        repo = new Repo();
        pse = new Pse();
        vms = new Vms();
        jobs = new Jobs();
        history = new History();
        guard = new Guard();
        clock = new Clock();
        trunks = mock(VoiceTrunkService.class);
        numbers = mock(VoiceNumberService.class);
        when(numbers.findOwner(any(), any())).thenReturn(new OwnerRef(DOMAIN, false, "x"));
        when(trunks.create(any(TrunkSpec.class))).thenReturn(new TrunkCreated(newTrunk, "otw-secret-pw"));
        when(trunks.find("76778")).thenReturn(newTrunk);
        when(trunks.fetchPassword(any(TrunkRef.class))).thenReturn("otw-secret-pw");
        repo.trunkRefs.put(5L, newTrunk);
        PbxSetupFlow.Timing t = new PbxSetupFlow.Timing();
        flow = new PbxSetupFlow(repo, pse, vms, jobs, guard, history, trunks, numbers, () -> 1L, clock::millis, clock::sleep, t);
        pbx = repo.add("Reception PBX", "vm-1", PbxRow.PENDING);
        vms.vm("vm-1", "Running", "203.0.113.10");
    }

    private PbxSpec fullSpec() {
        PbxSpec s = new PbxSpec();
        s.adminEmail = "admin@customer.example";
        s.offeringId = "offering-1";
        s.extensions.add(new PbxSpec.Ext("101", "Front Desk", "front@customer.example"));
        s.extensions.add(new PbxSpec.Ext("102", "Sales", null));
        s.dids.add("0862884915");
        return s.validated();
    }

    private PbxSetupFlow.Outcome setup(String code) {
        return flow.setup(pbx.uuid, code, fullSpec(), DOMAIN, "job-1", 9L, null);
    }

    @Test
    public void aNewPseIsActivatedThenConfiguredAndTheSecretsStayOut() {
        PbxSetupFlow.Outcome o = setup(CODE);
        assertTrue(o.message, o.ok);
        assertEquals(JobState.COMPLETED, jobs.state);
        assertEquals(PbxRow.COMPLETED, pbx.setupState);
        assertEquals("https://203.0.113.10:8088", pbx.baseUrl);
        assertNotNull("the certificate is pinned on first contact", pbx.tlsSha256);
        assertEquals("83.25.0.27", pbx.version);
        // activation: the code reached the PBX once, the generated password was stored and sent
        assertEquals(1, pse.initialSetupCalls);
        assertEquals(CODE, pse.lastActivationCode);
        assertEquals("the PSE's own timezone label, not Asia/Perth", "UTC+8 Australia/Perth", pse.lastTimezone);
        assertEquals(pse.lastAdminPassword, repo.adminPassword(pbx.uuid));
        assertTrue(pse.lastAdminPassword.matches("(?=.*[A-Z])(?=.*[a-z])(?=.*\\d).{10,}"));
        assertEquals("client-id", repo.credentials.get(pbx.uuid)[0]);
        // configure: trunk from OTW with IP auth, the PBX trunk with the OTW password, extensions, routes, DIDs at OTW
        ArgumentCaptor<TrunkSpec> spec = ArgumentCaptor.forClass(TrunkSpec.class);
        verify(trunks).create(spec.capture());
        assertEquals(Arrays.asList("203.0.113.10/32"), spec.getValue().ipAuth);
        assertEquals(7L, spec.getValue().offeringId);
        assertEquals("otw-secret-pw", pse.lastTrunkPassword);
        assertEquals(Arrays.asList("trunk NetSIP_76778", "extension 101", "extension 102", "inbound NetSIP_Inbound [61862884915] ext=" + pse.extensions.get(0).id,
                "outbound NetSIP_Outbound 2"), pse.writes);
        verify(numbers).route(eq("61862884915"), anyList(), eq(9L));
        assertEquals(Long.valueOf(5), pbx.trunkId);
        // the activation code, the admin password and the OTW password never reach the job, History or the saved spec
        String recorded = jobs.all() + "\n" + history.all() + "\n" + repo.specs.get(pbx.uuid);
        for (String secret : new String[] {CODE, pse.lastAdminPassword, "otw-secret-pw", "client-secret"}) {
            assertFalse("leaked " + secret, recorded.contains(secret));
        }
    }

    @Test
    public void dryRunSendsNothingAndStoresNoPassword() {
        guard.mode = Mode.DRYRUN;
        PbxSetupFlow.Outcome o = setup(CODE);
        assertTrue(o.message, o.ok);
        assertEquals(0, pse.initialSetupCalls);
        assertNull(repo.adminPassword(pbx.uuid));
        assertFalse(pbx.hasApiCredentials);
        assertTrue(jobs.all(), jobs.all().contains("dryrun: would POST wizard/initial_setup (activation.code=***"));
        assertFalse(jobs.all().contains(CODE));
        verify(trunks, never()).create(any());
        verify(numbers, never()).route(any(), anyList(), anyLong());
    }

    @Test
    public void aDryRunOnAConfiguredPbxRecordsEachWrite() {
        pbx.hasApiCredentials = true;
        pbx.baseUrl = "https://203.0.113.10:8088";
        pbx.setupState = PbxRow.COMPLETED;
        guard.mode = Mode.DRYRUN;
        PbxSetupFlow.Outcome o = flow.configure(pbx.uuid, fullSpec(), DOMAIN, "job-1", 9L);
        assertTrue(o.message, o.ok);
        assertTrue(pse.writes.isEmpty());
        assertTrue(jobs.all(), jobs.all().contains("dryrun: would extension 101 (Front Desk)"));
        assertTrue(jobs.all().contains("dryrun: would route 1 number(s)"));
        verify(trunks, never()).create(any());
    }

    @Test
    public void aFailedSetupResumesWithoutTheCodeAndWithoutActivatingAgain() {
        pse.apiFailure = new YeastarException("PBX error 70656 API FUNCTION IS NOT ENABLED", 70656);
        PbxSetupFlow.Outcome first = setup(CODE);
        assertFalse(first.ok);
        assertEquals(JobState.FAILED, jobs.state);
        assertEquals(PbxRow.FAILED, pbx.setupState);
        assertTrue(first.message, first.message.contains("Integrations > API"));
        assertEquals("the lockout rule: one token request, no retry on 70656", 1, pse.tokenAttempts);
        // the administrator enabled the API; run again with no code
        pse.apiFailure = null;
        PbxSetupFlow.Outcome second = setup(null);
        assertTrue(second.message, second.ok);
        assertEquals("the PSE is not activated twice", 1, pse.initialSetupCalls);
        assertEquals(PbxRow.COMPLETED, pbx.setupState);
        assertNull("the clock of the watchdog stops with the setup", pbx.runningSince);
    }

    @Test
    public void tokenRequestsAreCappedAtTwoWhenTheApiKeepsFailing() {
        pse.apiFailure = new YeastarException("get_token failed: connection reset");
        PbxSetupFlow.Outcome o = setup(CODE);
        assertFalse(o.ok);
        assertEquals(2, pse.tokenAttempts);
    }

    @Test
    public void aRefusedInitialSetupDropsTheFreshPasswordAndFails() {
        pse.initialSetupFailure = new YeastarException("PBX error 40002 PARAMETER ERROR", 40002);
        PbxSetupFlow.Outcome o = setup(CODE);
        assertFalse(o.ok);
        assertNull(repo.adminPassword(pbx.uuid));
        assertFalse(pbx.hasApiCredentials);
        assertEquals(PbxRow.FAILED, pbx.setupState);
    }

    @Test
    public void anUnclearInitialSetupKeepsThePasswordBecauseThePbxMayHaveTakenIt() {
        pse.initialSetupFailure = new YeastarException("wizard/initial_setup failed: timed out", new java.io.IOException("timed out"));
        PbxSetupFlow.Outcome o = setup(CODE);
        assertFalse(o.ok);
        assertNotNull(repo.adminPassword(pbx.uuid));
        assertTrue(o.message, o.message.contains("may have been activated"));
    }

    @Test
    public void theCodeIsRequiredUntilActivated() {
        PbxSetupFlow.Outcome o = setup("  ");
        assertFalse(o.ok);
        assertEquals(0, pse.initialSetupCalls);
        assertTrue(o.message, o.message.contains("activation code"));
    }

    @Test
    public void aVmThatNeverBootsFailsInsteadOfWaitingForever() {
        vms.vm("vm-1", "Starting", null);
        PbxSetupFlow.Outcome o = setup(CODE);
        assertFalse(o.ok);
        assertTrue(o.message, o.message.contains("Running"));
        assertEquals(0, pse.initialSetupCalls);
    }

    @Test
    public void pseNamesHaveNoSpacesAndAreBounded() {
        assertEquals("NetSIP_76778", PseApi.pseName("NetSIP 76778"));
        assertEquals("a_b-c", PseApi.pseName("  a  /  b-c "));
        assertEquals("NetSIP_Inbound", PseApi.pseName("NetSIP_Inbound"));
        assertEquals(63, PseApi.pseName("x".repeat(100)).length());
        assertEquals("", PseApi.pseName(null));
    }

    @Test
    public void aResumeWithoutAnAddressFallsBackToTheStoredPbxAddress() {
        pbx = repo.add("Resumed PBX", null, PbxRow.PENDING);
        pbx.baseUrl = "https://203.0.113.10:8088";
        PbxSetupFlow.Outcome o = flow.setup(pbx.uuid, CODE, fullSpec(), DOMAIN, "job-1", 9L, null);
        assertTrue(o.message, o.ok);
        assertEquals("https://203.0.113.10:8088", pbx.baseUrl);
    }

    @Test
    public void configureTwiceCreatesNothingTheSecondTime() {
        pbx.hasApiCredentials = true;
        pbx.baseUrl = "https://203.0.113.10:8088";
        pbx.setupState = PbxRow.COMPLETED;
        PbxSetupFlow.Outcome one = flow.configure(pbx.uuid, fullSpec(), DOMAIN, "job-1", 9L);
        assertTrue(one.message, one.ok);
        int writes = pse.writes.size();
        assertEquals(5, writes);
        PbxSetupFlow.Outcome two = flow.configure(pbx.uuid, fullSpec(), DOMAIN, "job-1", 9L);
        assertTrue(two.message, two.ok);
        assertEquals("nothing is created again", writes, pse.writes.size());
        verify(trunks, times(1)).create(any());
        // the second run read the trunk password live because an earlier run created the trunk, and only for a PBX that lacked it
        verify(trunks, never()).fetchPassword(any());
    }

    @Test
    public void aSameNamedTrunkWithDifferentValuesIsAConflictNotAnOverwrite() {
        pbx.hasApiCredentials = true;
        pbx.baseUrl = "https://203.0.113.10:8088";
        pbx.setupState = PbxRow.COMPLETED;
        pse.createRegisterTrunk("NetSIP_76778", "other.example.com", 5060, "someone", "pw", "someone", "ulaw");
        pse.writes.clear();
        PbxSpec s = fullSpec();
        s.offeringId = null;
        s.trunkSipUser = "76778";
        PbxSetupFlow.Outcome o = flow.configure(pbx.uuid, s.validated(), DOMAIN, "job-1", 9L);
        assertFalse(o.ok);
        assertTrue(o.message, o.message.contains("Conflict"));
        assertTrue("nothing was changed on the PBX", pse.writes.isEmpty());
    }

    @Test
    public void anExistingTrunkOfTheCustomerIsReusedWithALiveReadOfItsPassword() {
        pbx.hasApiCredentials = true;
        pbx.baseUrl = "https://203.0.113.10:8088";
        pbx.setupState = PbxRow.COMPLETED;
        PbxSpec s = fullSpec();
        s.offeringId = null;
        s.trunkSipUser = "76778";
        PbxSetupFlow.Outcome o = flow.configure(pbx.uuid, s.validated(), DOMAIN, "job-1", 9L);
        assertTrue(o.message, o.ok);
        verify(trunks, never()).create(any());
        verify(trunks).fetchPassword(any(TrunkRef.class));
        assertEquals("otw-secret-pw", pse.lastTrunkPassword);
        assertTrue(history.all(), history.all().contains("Password of trunk 76778 read from OTW"));
    }

    @Test
    public void anotherCustomersTrunkOrNumberIsRefusedBeforeAnythingIsWritten() {
        pbx.hasApiCredentials = true;
        pbx.baseUrl = "https://203.0.113.10:8088";
        pbx.setupState = PbxRow.COMPLETED;
        newTrunk.domainId = 99L;
        PbxSpec s = fullSpec();
        s.offeringId = null;
        s.trunkSipUser = "76778";
        assertFalse(flow.configure(pbx.uuid, s.validated(), DOMAIN, "job-1", 9L).ok);
        assertTrue(pse.writes.isEmpty());
        newTrunk.domainId = DOMAIN;
        when(numbers.findOwner(any(), any())).thenReturn(new OwnerRef(99, false, "x"));
        PbxSetupFlow.Outcome o = flow.configure(pbx.uuid, fullSpec(), DOMAIN, "job-1", 9L);
        assertFalse(o.ok);
        assertTrue(o.message, o.message.contains("not assigned to this customer"));
        assertTrue(pse.writes.isEmpty());
    }

    @Test
    public void offModeRefusesAndNothingIsSent() {
        guard.mode = Mode.OFF;
        PbxSetupFlow.Outcome o = setup(CODE);
        assertFalse(o.ok);
        assertEquals(0, pse.initialSetupCalls);
    }

    @Test
    public void firmwareOlderThanTheWizardApiIsRefused() {
        pse.firmware = "83.20.0.74";
        PbxSetupFlow.Outcome o = setup(CODE);
        assertFalse(o.ok);
        assertTrue(o.message, o.message.contains("83.24.0.30"));
        assertEquals(-1, PbxSetupFlow.compareVersions("83.24.0.29", "83.24.0.30"));
        assertEquals(0, PbxSetupFlow.compareVersions("83.24.0.30", "83.24.0.30"));
        assertEquals(1, PbxSetupFlow.compareVersions("83.25.0.27", "83.24.0.30"));
    }
}
