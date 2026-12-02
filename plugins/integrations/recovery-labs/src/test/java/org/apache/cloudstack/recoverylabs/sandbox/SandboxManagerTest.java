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
package org.apache.cloudstack.recoverylabs.sandbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabScriptResponse;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabVlanResponse;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.junit.Test;

import com.cloud.domain.dao.DomainDao;

/** The seven commands' logic: refusals are all-or-nothing, scripts are versioned, only a Root Admin sees a body. */
public class SandboxManagerTest {
    private final MemSandboxStore store = new MemSandboxStore();
    private final RlAccess access = mock(RlAccess.class);
    private final HistoryService history = mock(HistoryService.class);
    private final Map<Integer, String> networks = new HashMap<>();
    private final Fixture.StepClock clock = new Fixture.StepClock();
    private final SandboxManagerImpl mgr;

    public SandboxManagerTest() {
        networks.put(1500, "Customer tier");
        VlanRules.NetworkFacts facts = new VlanRules.NetworkFacts() {
            @Override
            public List<VlanRules.Range> guestRanges() {
                return Collections.singletonList(new VlanRules.Range(1001, 1099, "physical network Guest"));
            }

            @Override
            public Map<Integer, String> networkVlans() {
                return networks;
            }

            @Override
            public Map<Integer, String> reservedVlans() {
                return Collections.singletonMap(120, "management");
            }
        };
        when(access.isRootAdmin()).thenReturn(true);
        when(access.callerUserId()).thenReturn(2L);
        mgr = new SandboxManagerImpl(store, access, history, mock(DomainDao.class), facts, clock);
    }

    private static void refused(Runnable r, ApiErrorCode code, String fragment) {
        try {
            r.run();
            fail("expected a refusal containing: " + fragment);
        } catch (ServerApiException e) {
            assertEquals(code, e.getErrorCode());
            assertTrue(e.getDescription(), e.getDescription().contains(fragment));
        }
    }

    // ---------------------------------------------------------------- VLANs

    @Test
    public void addingAGoodRangeAddsEveryVlanFreeAndRecordsHistory() {
        List<RecoveryLabVlanResponse> added = mgr.addVlans("1101-1103");
        assertEquals(3, added.size());
        assertEquals(3, store.listVlans("free", null).size());
        verify(history, org.mockito.Mockito.times(3)).record(anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test
    public void oneBadVlanInTheRequestMeansNoneIsAddedAndEveryReasonIsGiven() {
        refused(() -> mgr.addVlans("1101,1050,1500,120,300,1100"), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "No VLAN was added");
        assertTrue(store.listVlans(null, null).isEmpty());
        try {
            mgr.addVlans("1101,1050,1500,120,300,1100");
        } catch (ServerApiException e) {
            String d = e.getDescription();
            assertTrue(d, d.contains("guest VLAN range 1001-1099") && d.contains("Customer tier") && d.contains("management") && d.contains("VLAN 300")
                    && d.contains("VLAN 1100 is never used for a lab"));
            assertTrue(d, !d.contains("VLAN 1101 "));
        }
    }

    @Test
    public void aVlanAlreadyInThePoolIsRefused() {
        mgr.addVlans("1101");
        refused(() -> mgr.addVlans("1101-1102"), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "VLAN 1101 is already in the pool");
        assertEquals(1, store.listVlans(null, null).size());
    }

    @Test
    public void aMalformedListIsAParameterError() {
        refused(() -> mgr.addVlans("11x0"), ApiErrorCode.PARAM_ERROR, "not a VLAN id");
    }

    @Test
    public void onlyFreeVlansCanBeRemovedAndTheRequestIsAllOrNothing() {
        mgr.addVlans("1101-1103");
        store.lease(7, clock.instant());
        refused(() -> mgr.removeVlans("1101-1102"), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "VLAN 1101 is leased by a run");
        assertEquals("nothing was removed", 3, store.listVlans(null, null).size());
        store.quarantine(7, 1101, "teardown incomplete", clock.instant());
        refused(() -> mgr.removeVlans("1101"), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Orphans page");
        refused(() -> mgr.removeVlans("1102,1200"), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "VLAN 1200 is not in the pool");
        mgr.removeVlans("1102-1103");
        assertEquals(1, store.listVlans(null, null).size());
    }

    @Test
    public void listFiltersByStateAndRejectsAnUnknownState() {
        mgr.addVlans("1101-1102");
        store.lease(7, clock.instant());
        assertEquals(1, mgr.listVlans(null, "leased").size());
        assertEquals(2, mgr.listVlans(null, null).size());
        refused(() -> mgr.listVlans(null, "busy"), ApiErrorCode.PARAM_ERROR, "free, leased or quarantined");
    }

    @Test
    public void aNonAdminCannotTouchThePool() {
        doThrow(new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this")).when(access).requireRootAdmin();
        refused(() -> mgr.addVlans("1101"), ApiErrorCode.ACCOUNT_ERROR, "Root Admin");
        refused(() -> mgr.removeVlans("1101"), ApiErrorCode.ACCOUNT_ERROR, "Root Admin");
        refused(() -> mgr.listVlans(null, null), ApiErrorCode.ACCOUNT_ERROR, "Root Admin");
        refused(() -> mgr.createScript(params("x", "true")), ApiErrorCode.ACCOUNT_ERROR, "Root Admin");
        assertTrue(store.listVlans(null, null).isEmpty());
    }

    // ---------------------------------------------------------------- scripts

    private static SandboxService.ScriptParams params(String name, String body) {
        SandboxService.ScriptParams p = new SandboxService.ScriptParams();
        p.name = name;
        p.body = body;
        return p;
    }

    @Test
    public void anEditWritesTheNextVersionAndKeepsWhatWasNotChanged() {
        RecoveryLabScriptResponse v1 = mgr.createScript(params("smb-check", "smbclient -L //$RL_IP -N\n"));
        SandboxService.ScriptParams edit = new SandboxService.ScriptParams();
        edit.body = "smbclient -L //$RL_IP -N -m SMB3\n";
        RecoveryLabScriptResponse v2 = mgr.updateScript(readId(v1), edit);
        SandboxStore.ScriptRow latest = store.findScript("smb-check", null);
        assertEquals(2, latest.version);
        assertEquals("sh", latest.interpreter);
        assertEquals(300, latest.timeoutSec);
        assertEquals(1, store.findScript("smb-check", 1).version);
        assertTrue(store.findScript("smb-check", 1).body.contains("-L //$RL_IP -N\n"));
        assertEquals("smbclient -L //$RL_IP -N -m SMB3\n", latest.body);
        assertTrue(readId(v2) != null);
    }

    private static String readId(RecoveryLabScriptResponse r) {
        try {
            java.lang.reflect.Field f = RecoveryLabScriptResponse.class.getDeclaredField("id");
            f.setAccessible(true);
            return (String) f.get(r);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void listShowsTheLatestVersionOfEachScriptOrEveryVersion() {
        RecoveryLabScriptResponse a = mgr.createScript(params("a", "true"));
        mgr.updateScript(readId(a), new SandboxService.ScriptParams());
        mgr.createScript(params("b", "true"));
        assertEquals(2, mgr.listScripts(null, null, false).size());
        assertEquals(3, mgr.listScripts(null, null, true).size());
        assertEquals(2, mgr.listScripts(null, "a", true).size());
    }

    @Test
    public void deletingMakesEveryVersionUnusableAndARecreateContinuesTheNumbering() {
        RecoveryLabScriptResponse a = mgr.createScript(params("a", "true"));
        mgr.updateScript(readId(a), new SandboxService.ScriptParams());
        mgr.deleteScript(readId(a));
        assertNull(store.findScript("a", null));
        assertNull(store.findScript("a", 1));
        assertTrue(mgr.listScripts(null, null, true).isEmpty());
        mgr.createScript(params("a", "false"));
        assertEquals("a recreated name never reuses a version a run may have recorded", 3, store.findScript("a", null).version);
        refused(() -> mgr.deleteScript("nope"), ApiErrorCode.PARAM_ERROR, "No script");
    }

    @Test
    public void aSecondCreateOfTheSameNameIsRefusedAndPointsAtEdit() {
        mgr.createScript(params("a", "true"));
        refused(() -> mgr.createScript(params("a", "true")), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "edit it to write a new version");
    }

    @Test
    public void scriptLimitsAreEnforced() {
        refused(() -> mgr.createScript(params("bad name", "true")), ApiErrorCode.PARAM_ERROR, "1 to 64");
        refused(() -> mgr.createScript(params("x", "  ")), ApiErrorCode.PARAM_ERROR, "empty");
        StringBuilder big = new StringBuilder();
        while (big.length() <= 65536) {
            big.append("# line of padding\n");
        }
        refused(() -> mgr.createScript(params("x", big.toString())), ApiErrorCode.PARAM_ERROR, "64 KiB");
        SandboxService.ScriptParams slow = params("x", "true");
        slow.timeoutSec = 301;
        refused(() -> mgr.createScript(slow), ApiErrorCode.PARAM_ERROR, "1 to 300");
        SandboxService.ScriptParams py = params("x", "true");
        py.interpreter = "python";
        refused(() -> mgr.createScript(py), ApiErrorCode.PARAM_ERROR, "interpreter");
        assertTrue(store.listScripts(true, null, null).isEmpty());
    }

    @Test
    public void aBodyOfExactly64KibIsAccepted() {
        StringBuilder exact = new StringBuilder();
        while (exact.length() < 65536) {
            exact.append('#');
        }
        mgr.createScript(params("exact", exact.toString()));
        assertEquals(65536, store.findScript("exact", null).body.length());
    }

    @Test
    public void aCustomerSeesNameAndDescriptionButNeverTheBody() {
        mgr.createScript(params("smb-check", "echo secret-ish body"));
        when(access.isRootAdmin()).thenReturn(false);
        when(access.callerDomainId()).thenReturn(5L);
        List<RecoveryLabScriptResponse> list = mgr.listScripts(null, null, false);
        assertEquals(1, list.size());
        verify(access).requireRead(5L);
        assertNull(bodyOf(list.get(0)));
        when(access.isRootAdmin()).thenReturn(true);
        assertEquals("echo secret-ish body", bodyOf(mgr.listScripts(null, null, false).get(0)));
    }

    private static String bodyOf(RecoveryLabScriptResponse r) {
        try {
            java.lang.reflect.Field f = RecoveryLabScriptResponse.class.getDeclaredField("body");
            f.setAccessible(true);
            return (String) f.get(r);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void aCustomerOfADomainWithoutRecoveryLabsIsRefusedTheList() {
        when(access.isRootAdmin()).thenReturn(false);
        when(access.callerDomainId()).thenReturn(5L);
        doThrow(new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Recovery Labs is not enabled for this domain")).when(access).requireRead(5L);
        refused(() -> mgr.listScripts(null, null, false), ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "not enabled");
        verify(history, never()).record(anyString(), anyString(), anyString(), anyString(), any());
    }
}
