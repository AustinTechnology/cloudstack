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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.utils.exception.CloudRuntimeException;

public class FileServerAgentTest {
    private static final long VM = 77L;

    private FileServerAgent agent;
    private JobStore jobs;
    private FileServerStore servers;
    private GuestAgentChannel channel;
    private FileServerFlavor flavor;
    private FileServer server;

    @Before
    public void setUp() {
        agent = new FileServerAgent();
        jobs = mock(JobStore.class);
        servers = mock(FileServerStore.class);
        channel = mock(GuestAgentChannel.class);
        flavor = mock(FileServerFlavor.class);
        ReflectionTestUtils.setField(agent, "jobs", jobs);
        ReflectionTestUtils.setField(agent, "servers", servers);
        ReflectionTestUtils.setField(agent, "channels", List.of(channel));
        ReflectionTestUtils.setField(agent, "flavors", List.of(flavor));
        when(flavor.name()).thenReturn("samba");
        server = new FileServer();
        server.id = 5;
        server.uuid = "u-5";
        server.flavor = "samba";
        server.hostname = "FS01";
        server.ipMode = "dhcp";
        server.dnsServers = "10.0.0.1,10.0.0.2";
        server.allowedCidrs = "10.0.0.0/24";
        JobStore.Job job = new JobStore.Job();
        job.id = 99;
        when(jobs.start(anyLong(), anyString(), any(), any(), any())).thenReturn(job);
    }

    @Test
    public void aSuccessfulJobIsRecordedCompletedAndReturnsItsResult() {
        String result = agent.run(5, "apply", "{}", 1L, null, job -> "{\"ok\":true}");
        assertEquals("{\"ok\":true}", result);
        verify(jobs).finish(99, JobStore.COMPLETED, "{\"ok\":true}");
    }

    @Test
    public void aTimeoutIsRecordedAsTimedOutAndAnythingElseAsFailed() {
        assertThrows(CloudRuntimeException.class, () -> agent.run(5, "apply", "{}", 1L, null, job -> {
            throw new GuestAgentChannel.GuestAgentTimeoutException("no answer");
        }));
        verify(jobs).finish(99, JobStore.TIMED_OUT, "no answer");
        assertThrows(CloudRuntimeException.class, () -> agent.run(5, "apply", "{}", 1L, null, job -> {
            throw new GuestAgentChannel.GuestAgentException("exit 1");
        }));
        verify(jobs).finish(99, JobStore.FAILED, "exit 1");
    }

    @Test
    public void theSecretGoesToTheJobStoreOnlyAndNeverIntoTheRequest() {
        agent.run(5, "join", "{\"realm\":\"corp\"}", 1L, "Canary-Pass-1", job -> "{}");
        ArgumentCaptor<String> request = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> secret = ArgumentCaptor.forClass(String.class);
        verify(jobs).start(eq(5L), eq("join"), request.capture(), eq(1L), secret.capture());
        assertEquals("Canary-Pass-1", secret.getValue());
        assertFalse(request.getValue().contains("Canary"));
    }

    @Test
    public void withoutAChannelNothingIsAvailable() {
        ReflectionTestUtils.setField(agent, "channels", List.of());
        assertFalse(agent.channelAvailable());
        assertThrows(CloudRuntimeException.class, () -> agent.execute(VM, new AgentPayload().command(5, "true")));
    }

    @Test
    public void flavoursAreFoundByName() {
        assertEquals(flavor, agent.flavor("samba"));
        assertEquals(null, agent.flavor("windows"));
        assertEquals(List.of("samba"), agent.flavorNames());
        assertThrows(CloudRuntimeException.class, () -> {
            server.flavor = "windows";
            agent.requireFlavor(server);
        });
    }

    @Test
    public void executeWritesTheFilesThenRunsTheCommandAndAFailureCarriesTheErrorOutput() throws Exception {
        AgentPayload p = new AgentPayload().write("/opt/agent", "#!/bin/sh", "0755").command(30, "/opt/agent", "apply");
        when(channel.exec(eq(VM), eq(List.of("/opt/agent", "apply")), any(), eq(30))).thenReturn(new GuestAgentChannel.ExecResult(0, "done", ""));
        assertEquals("done", agent.execute(VM, p));
        InOrder order = inOrder(channel);
        order.verify(channel).writeFile(eq(VM), eq("/opt/agent"), any(), eq("0755"));
        order.verify(channel).exec(eq(VM), any(), any(), anyInt());

        when(channel.exec(eq(VM), any(), any(), anyInt())).thenReturn(new GuestAgentChannel.ExecResult(3, "", "boom password=Canary-Pass-2"));
        GuestAgentChannel.GuestAgentException e = assertThrows(GuestAgentChannel.GuestAgentException.class, () -> agent.execute(VM, p));
        assertTrue(e.getMessage(), e.getMessage().contains("exited with 3"));
        assertFalse("an error from the guest is redacted", e.getMessage().contains("Canary-Pass-2"));
    }

    @Test
    public void theSecretFileIsWrittenWithModeZeroSixHundredAndDeletedEvenWhenTheCommandFails() throws Exception {
        when(channel.exec(eq(VM), eq(List.of("/opt/join")), any(), anyInt())).thenReturn(new GuestAgentChannel.ExecResult(1, "", "denied"));
        AgentPayload p = new AgentPayload().command(30, "/opt/join");
        assertThrows(GuestAgentChannel.GuestAgentException.class, () -> agent.executeWithSecretFile(VM, p, "/run/fsagent/join.secret", "Canary-Pass-3"));
        ArgumentCaptor<byte[]> content = ArgumentCaptor.forClass(byte[].class);
        verify(channel).writeFile(eq(VM), eq("/run/fsagent/join.secret"), content.capture(), eq("0600"));
        assertEquals("Canary-Pass-3", new String(content.getValue(), StandardCharsets.UTF_8));
        verify(channel).exec(VM, List.of("rm", "-f", "/run/fsagent/join.secret"), null, 30);
        // the secret is never an argument
        ArgumentCaptor<List<String>> argv = ArgumentCaptor.forClass(List.class);
        verify(channel, org.mockito.Mockito.atLeastOnce()).exec(eq(VM), argv.capture(), any(), anyInt());
        for (List<String> a : argv.getAllValues()) {
            assertFalse(a.toString().contains("Canary"));
        }
    }

    @Test
    public void theDesiredStateHasCoreSectionsAndTheContributorsAndNoSecret() {
        ReflectionTestUtils.setField(agent, "contributors", List.<DesiredStateContributor>of((s, d) -> d.section("shares", List.of(Map.of("name", "finance")))));
        server.ipMode = "static";
        server.staticIp = "10.9.0.5";
        server.netmask = "255.255.255.0";
        server.gateway = "10.9.0.1";
        server.realm = "corp.example";
        String json = agent.desiredState(server).toJson();
        for (String expected : new String[] {"\"version\":1", "\"hostname\":\"FS01\"", "\"address\":\"10.9.0.5\"", "\"gateway\":\"10.9.0.1\"", "\"dns\":[\"10.0.0.1\",\"10.0.0.2\"]",
                "\"smbFrom\":[\"10.0.0.0/24\"]", "\"realm\":\"corp.example\"", "\"shares\":[{\"name\":\"finance\"}]"}) {
            assertTrue(expected + " in " + json, json.contains(expected));
        }
        assertFalse(json.toLowerCase().contains("password"));
    }

    @Test
    public void bootstrapWaitsForTheGuestAgentInstallsTheAgentAppliesTheStateAndStoresTheStatus() throws Exception {
        when(channel.ping(VM)).thenReturn(true);
        when(flavor.bootstrap(server)).thenReturn(new AgentPayload().command(60, "/boot/install"));
        when(flavor.render(any())).thenReturn(new AgentPayload().command(60, "/opt/agent", "apply"));
        when(flavor.status(server)).thenReturn(new AgentPayload().command(30, "/opt/agent", "status"));
        when(channel.exec(eq(VM), any(), any(), anyInt())).thenReturn(new GuestAgentChannel.ExecResult(0, "{\"health\":\"ok\"}", ""));
        AgentStatus st = new AgentStatus();
        st.health = "ok";
        st.agentVersion = "1";
        st.capacityBytes = 100L;
        st.usedBytes = 10L;
        when(flavor.parseStatus("{\"health\":\"ok\"}")).thenReturn(st);

        assertEquals("{\"health\":\"ok\"}", agent.bootstrap(server, VM));

        InOrder order = inOrder(channel, servers);
        order.verify(channel).ping(VM);
        order.verify(channel).exec(eq(VM), eq(List.of("/boot/install")), any(), anyInt());
        order.verify(channel).exec(eq(VM), eq(List.of("/opt/agent", "apply")), any(), anyInt());
        order.verify(channel).exec(eq(VM), eq(List.of("/opt/agent", "status")), any(), anyInt());
        order.verify(servers).updateStatus(5L, "ok", "1", 100L, 10L, null, "{\"health\":\"ok\"}");
        verify(servers, never()).markRemoved(anyLong());
    }
}
