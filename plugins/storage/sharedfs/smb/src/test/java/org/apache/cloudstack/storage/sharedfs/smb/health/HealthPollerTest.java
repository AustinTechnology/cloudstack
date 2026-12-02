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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.List;

import org.apache.cloudstack.storage.sharedfs.smb.core.AgentStatus;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAlerts;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/** The poller with the real {@link FileSharesAlerts} over a mocked alert manager, so the transition rules are tested end to end. */
public class HealthPollerTest {
    private HealthStore store;
    private FileServerStore servers;
    private FileServerAgent agent;
    private FileServerFlavor flavor;
    private AlertManager alertManager;
    private HealthPoller poller;
    private HealthTarget target;
    private FileServer server;

    private static void set(Object o, String field, Object value) throws Exception {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, value);
    }

    @Before
    public void setUp() throws Exception {
        store = mock(HealthStore.class);
        servers = mock(FileServerStore.class);
        agent = mock(FileServerAgent.class);
        flavor = mock(FileServerFlavor.class);
        alertManager = mock(AlertManager.class);
        DataCenterDao zones = mock(DataCenterDao.class);
        DataCenterVO zone = mock(DataCenterVO.class);
        when(zone.getId()).thenReturn(1L);
        when(zones.listAll()).thenReturn(List.of(zone));
        FileSharesAlerts alerts = new FileSharesAlerts();
        set(alerts, "alertManager", alertManager);
        set(alerts, "dataCenterDao", zones);
        poller = new HealthPoller();
        set(poller, "store", store);
        set(poller, "servers", servers);
        set(poller, "agent", agent);
        set(poller, "alerts", alerts);

        target = new HealthTarget();
        target.id = 5;
        target.uuid = "uuid-5";
        target.hostname = "FS01";
        target.name = "files";
        target.domainName = "ACME";
        target.vmId = 77L;
        target.sharedFsState = "Ready";
        target.health = "ok";
        when(store.liveServers()).thenReturn(List.of(target));
        server = new FileServer();
        server.id = 5;
        server.flavor = "samba";
        when(servers.findById(5)).thenReturn(server);
        when(agent.channelAvailable()).thenReturn(true);
        when(agent.flavor("samba")).thenReturn(flavor);
    }

    private void agentAnswers(String health, String directory, Long capacity, Long used) throws Exception {
        AgentStatus st = new AgentStatus();
        st.health = health;
        st.directoryState = directory;
        st.capacityBytes = capacity;
        st.usedBytes = used;
        doReturn("{}").when(agent).refreshStatus(server, 77L, flavor);
        when(flavor.parseStatus("{}")).thenReturn(st);
    }

    private void agentFails() throws Exception {
        doThrow(new GuestAgentChannel.GuestAgentException("no answer, password=hunter2")).when(agent).refreshStatus(server, 77L, flavor);
    }

    private int alertsSent() {
        return org.mockito.Mockito.mockingDetails(alertManager).getInvocations().size();
    }

    @Test
    public void aServerThatIsDownAtTheFirstEvaluationAfterARestartDoesNotAlertUntilItHasFailedEnoughTimes() throws Exception {
        agentFails();
        poller.pollOnce();
        poller.pollOnce();
        assertEquals(0, alertsSent());
        verify(store, never()).markDown(anyLong());
        poller.pollOnce();
        // third failure in a row: marked down, and the transition from the recorded "not yet down" raises the alert
        verify(store).markDown(5L);
        ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(alertManager).sendAlert(eq(FileSharesAlerts.ALERT_TYPE), eq(1L), isNull(), title.capture(), body.capture());
        assertTrue(title.getValue(), title.getValue().contains("files") && title.getValue().contains("is down"));
        assertTrue(body.getValue(), body.getValue().contains("3 times in a row"));
        assertTrue("secrets are redacted: " + body.getValue(), !body.getValue().contains("hunter2"));
    }

    @Test
    public void downAlertsOnceThenRecoveryAlertsOnceAndAnOkServerNeverAlerts() throws Exception {
        agentAnswers("ok", "joined", 1000L, 100L);
        poller.pollOnce();
        poller.pollOnce();
        assertEquals(0, alertsSent());
        agentFails();
        for (int i = 0; i < 5; i++) {
            poller.pollOnce();
        }
        verify(alertManager, times(1)).sendAlert(any(), anyLong(), any(), contains("is down"), anyString());
        agentAnswers("ok", "joined", 1000L, 100L);
        poller.pollOnce();
        verify(alertManager, times(1)).sendAlert(any(), anyLong(), any(), eq("Recovered: File server files (ACME) is down"), anyString());
        assertEquals(2, alertsSent());
    }

    @Test
    public void downHealthReportedByTheAgentAlertsToo() throws Exception {
        agentAnswers("ok", null, null, null);
        poller.pollOnce();
        agentAnswers("down", null, null, null);
        poller.pollOnce();
        verify(alertManager).sendAlert(any(), anyLong(), any(), contains("is down"), anyString());
    }

    @Test
    public void directoryUnreachableAndCapacityAlertOnTransitionAndRecover() throws Exception {
        agentAnswers("ok", "joined", 1000L, 500L);
        poller.pollOnce();
        agentAnswers("ok", "unreachable", 1000L, 900L);
        poller.pollOnce();
        verify(alertManager).sendAlert(any(), anyLong(), any(), contains("cannot reach its directory"), anyString());
        verify(alertManager).sendAlert(any(), anyLong(), any(), contains("90% full or more"), anyString());
        poller.pollOnce();
        assertEquals("no repeat while the problem stays", 2, alertsSent());
        agentAnswers("ok", "joined", 1000L, 899L);
        poller.pollOnce();
        verify(alertManager).sendAlert(any(), anyLong(), any(), eq("Recovered: File server files (ACME) cannot reach its directory"), anyString());
        verify(alertManager).sendAlert(any(), anyLong(), any(), eq("Recovered: File server files (ACME) is 90% full or more"), anyString());
        assertEquals(4, alertsSent());
    }

    @Test
    public void aStoppedGatewayIsNotPolledAndIsNotAFault() throws Exception {
        target.sharedFsState = "Stopped";
        agentFails();
        for (int i = 0; i < 5; i++) {
            poller.pollOnce();
        }
        verify(agent, never()).refreshStatus(any(), anyLong(), any());
        verify(store, never()).markDown(anyLong());
        assertEquals(0, alertsSent());
    }

    @Test
    public void withoutAGuestAgentChannelOrFlavourNothingIsPolledOrMarkedDown() throws Exception {
        when(agent.channelAvailable()).thenReturn(false);
        poller.pollOnce();
        when(agent.channelAvailable()).thenReturn(true);
        when(agent.flavor("samba")).thenReturn(null);
        poller.pollOnce();
        verify(agent, never()).refreshStatus(any(), anyLong(), any());
        verify(store, never()).markDown(anyLong());
    }

    @Test
    public void contributorConditionsGoThroughTheSameTransitionRulesAndAFailingContributorIsIsolated() throws Exception {
        agentAnswers("ok", null, null, null);
        boolean[] bad = {false};
        HealthContributor snapshots = new HealthContributor() {
            @Override
            public List<Condition> conditions(HealthTarget t) {
                return List.of(new Condition("snapshots:" + t.uuid, bad[0] ? FileSharesAlerts.State.PROBLEM : FileSharesAlerts.State.OK,
                        "Two scheduled snapshots failed", "body"));
            }
        };
        HealthContributor broken = new HealthContributor() {
            @Override
            public List<Condition> conditions(HealthTarget t) {
                throw new IllegalStateException("boom");
            }
        };
        set(poller, "contributors", List.of(broken, snapshots));
        poller.pollOnce();
        bad[0] = true;
        poller.pollOnce();
        verify(alertManager).sendAlert(any(), anyLong(), any(), eq("Two scheduled snapshots failed"), anyString());
    }
}
