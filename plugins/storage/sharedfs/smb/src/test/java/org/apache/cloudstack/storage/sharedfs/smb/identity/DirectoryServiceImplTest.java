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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAccess;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel.GuestAgentException;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.JobStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.JoinRequest;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerJobResponse;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.JoinFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.LeaveFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.TestFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.response.DirectoryTestResponse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.exception.CloudRuntimeException;

public class DirectoryServiceImplTest {
    private static final long SFS = 21L;
    private static final long SERVER = 5L;
    private static final long VM = 99L;
    private static final String PASS = "Canary-Pass-7!";
    private static final String GOOD = "{\"checks\":[{\"name\":\"dns.srv\",\"ok\":true},{\"name\":\"tcp.88\",\"target\":\"10.0.0.1\",\"ok\":true},{\"name\":\"tcp.389\",\"target\":\"10.0.0.1\",\"ok\":true},"
            + "{\"name\":\"tcp.88\",\"target\":\"10.0.0.2\",\"ok\":true},{\"name\":\"tcp.389\",\"target\":\"10.0.0.2\",\"ok\":true}]}";
    private static final String DC2_DOWN = "{\"checks\":[{\"name\":\"tcp.88\",\"target\":\"10.0.0.1\",\"ok\":true},{\"name\":\"tcp.389\",\"target\":\"10.0.0.1\",\"ok\":true},"
            + "{\"name\":\"tcp.88\",\"target\":\"10.0.0.2\",\"ok\":false,\"detail\":\"timed out\"},{\"name\":\"tcp.389\",\"target\":\"10.0.0.2\",\"ok\":false}]}";
    private static final String BAD = "{\"checks\":[{\"name\":\"tcp.88\",\"target\":\"10.0.0.1\",\"ok\":false,\"detail\":\"timed out\"}]}";

    private MockedStatic<CallContext> callContextMocked;
    private DirectoryServiceImpl service;
    private SharedFSDao sharedFSDao;
    private FileServerStore servers;
    private JobStore jobs;
    private HistoryStore history;
    private FileSharesAccess access;
    private FileServerAgent agent;
    private DirectoryStore directory;
    private SharedFSVO fs;
    private FileServer server;
    private FileServerFlavor flavor;
    private ExecutorService worker;

    private String preflightOutput = GOOD;
    private String leaveOutput = "{\"computerObjectRemoved\":true}";
    private GuestAgentException secretFailure;
    private final List<String> runRequests = new ArrayList<>();
    private final List<Object> runSecrets = new ArrayList<>();
    private final List<AgentPayload> executed = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        callContextMocked = mockStatic(CallContext.class);
        CallContext ctx = mock(CallContext.class);
        Account caller = mock(Account.class);
        when(caller.getId()).thenReturn(9L);
        when(ctx.getCallingAccount()).thenReturn(caller);
        when(ctx.getCallingUserId()).thenReturn(10L);
        callContextMocked.when(CallContext::current).thenReturn(ctx);

        service = new DirectoryServiceImpl();
        sharedFSDao = mock(SharedFSDao.class);
        servers = mock(FileServerStore.class);
        jobs = mock(JobStore.class);
        history = mock(HistoryStore.class);
        access = mock(FileSharesAccess.class);
        agent = mock(FileServerAgent.class);
        directory = mock(DirectoryStore.class);
        worker = mock(ExecutorService.class);
        for (Object[] f : new Object[][] {{"sharedFSDao", sharedFSDao}, {"accountMgr", mock(AccountManager.class)}, {"servers", servers}, {"jobs", jobs}, {"history", history},
                {"access", access}, {"agent", agent}, {"directory", directory}, {"commands", new DirectoryAgentCommands()}, {"worker", worker}}) {
            ReflectionTestUtils.setField(service, (String) f[0], f[1]);
        }
        service.startWaitSeconds = 0;
        when(worker.submit(any(Runnable.class))).thenAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        });

        fs = mock(SharedFSVO.class);
        when(fs.getId()).thenReturn(SFS);
        when(fs.getUuid()).thenReturn("fs-uuid");
        when(fs.getState()).thenReturn(SharedFS.State.Ready);
        when(fs.getVmId()).thenReturn(VM);
        when(fs.getDomainId()).thenReturn(7L);
        when(sharedFSDao.findById(SFS)).thenReturn(fs);
        server = new FileServer();
        server.id = SERVER;
        server.uuid = "srv-uuid";
        server.sharedFsId = SFS;
        server.hostname = "FS01";
        server.dnsServers = "10.0.0.1,10.0.0.2";
        server.directoryState = "not_joined";
        when(servers.findBySharedFs(SFS)).thenReturn(server);
        when(servers.findById(SERVER)).thenReturn(server);
        flavor = mock(FileServerFlavor.class);
        when(agent.requireFlavor(server)).thenReturn(flavor);
        when(flavor.join(any(FileServer.class), any(JoinRequest.class))).thenReturn(new AgentPayload().command(300, "/usr/local/sbin/fsagent", "join"));

        when(jobs.secretOf(77L)).thenReturn(PASS);
        when(agent.converge(any(FileServer.class), anyLong(), any(FileServerFlavor.class))).thenReturn("{}");
        when(agent.execute(eq(VM), any(AgentPayload.class))).thenAnswer(inv -> {
            AgentPayload p = inv.getArgument(1);
            executed.add(p);
            return p.argv.size() > 1 && "leave".equals(p.argv.get(1)) ? leaveOutput : preflightOutput;
        });
        when(agent.executeWithSecretFile(eq(VM), any(AgentPayload.class), anyString(), anyString())).thenAnswer(inv -> {
            if (secretFailure != null) {
                throw secretFailure;
            }
            AgentPayload p = inv.getArgument(1);
            executed.add(p);
            return "leave".equals(p.argv.get(1)) ? leaveOutput : "{\"netbiosDomain\":\"CORP\",\"fqdn\":\"fs01.corp.example.com\"}";
        });
        doAnswer(inv -> {
            String kind = inv.getArgument(1);
            runRequests.add(kind + " " + inv.getArgument(2));
            runSecrets.add(inv.getArgument(4));
            FileServerAgent.JobBody body = inv.getArgument(5);
            JobStore.Job job = new JobStore.Job();
            job.id = 77L;
            job.uuid = "job-1";
            job.kind = kind;
            job.userId = 10L;
            try {
                return body.run(job);
            } catch (GuestAgentException | RuntimeException e) {
                throw new CloudRuntimeException("File server job " + kind + " failed: " + e.getMessage(), e);
            }
        }).when(agent).run(eq(SERVER), anyString(), anyString(), any(), any(), any());
    }

    @After
    public void tearDown() {
        callContextMocked.close();
    }

    private JoinFileServerDomainCmd joinCmd() {
        JoinFileServerDomainCmd c = mock(JoinFileServerDomainCmd.class);
        when(c.getId()).thenReturn(SFS);
        when(c.getRealm()).thenReturn("Corp.Example.com");
        when(c.getUsername()).thenReturn("svc-join");
        when(c.getPassword()).thenReturn(PASS);
        when(c.getOu()).thenReturn("OU=Servers,DC=corp,DC=example,DC=com");
        when(c.getAdminGroup()).thenReturn("CORP\\File Admins");
        return c;
    }

    private LeaveFileServerDomainCmd leaveCmd(String user, String password) {
        LeaveFileServerDomainCmd c = mock(LeaveFileServerDomainCmd.class);
        when(c.getId()).thenReturn(SFS);
        when(c.getUsername()).thenReturn(user);
        when(c.getPassword()).thenReturn(password);
        return c;
    }

    private TestFileServerDomainCmd testCmd(String realm) {
        TestFileServerDomainCmd c = mock(TestFileServerDomainCmd.class);
        when(c.getId()).thenReturn(SFS);
        when(c.getRealm()).thenReturn(realm);
        return c;
    }

    private void joined() {
        server.directoryState = "joined";
        server.realm = "corp.example.com";
        server.netbiosDomain = "CORP";
        server.fqdn = "fs01.corp.example.com";
        server.ou = "OU=Servers";
    }

    /** Every string the lane wrote anywhere except the guest: History, job requests, directory columns. */
    private String everythingStored() {
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(history, org.mockito.Mockito.atLeast(0)).record(anyLong(), any(), anyString(), text.capture(), any());
        StringBuilder sb = new StringBuilder(String.join("|", text.getAllValues())).append(String.join("|", runRequests));
        ArgumentCaptor<String> cols = ArgumentCaptor.forClass(String.class);
        verify(servers, org.mockito.Mockito.atLeast(0)).updateDirectory(anyLong(), cols.capture(), any(), any(), any(), any());
        sb.append(String.join("|", cols.getAllValues()));
        return sb.toString();
    }

    // ---------------------------------------------------------------- join

    @Test
    public void joinRunsThePreflightThenJoinsRecordsTheDirectoryAndNeverStoresThePassword() throws Exception {
        FileServerJobResponse r = service.join(joinCmd());

        assertEquals("job-1", ReflectionTestUtils.getField(r, "id"));
        verify(access).requireManage(any(), eq(7L));
        InOrder order = inOrder(servers, agent, directory);
        order.verify(servers).updateDirectory(SERVER, "joining", "corp.example.com", null, "OU=Servers,DC=corp,DC=example,DC=com", null);
        order.verify(agent).execute(eq(VM), any(AgentPayload.class));
        order.verify(agent).executeWithSecretFile(eq(VM), any(AgentPayload.class), eq("/run/fsagent/join.secret"), eq(PASS));
        order.verify(servers).updateDirectory(SERVER, "joined", "corp.example.com", "CORP", "OU=Servers,DC=corp,DC=example,DC=com", "fs01.corp.example.com");
        order.verify(directory).setAdminGroup(SERVER, "CORP\\File Admins");
        verify(agent).converge(server, VM, flavor);
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.JOIN"), contains("corp.example.com"), eq(10L));
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.JOIN.DONE"), contains("joined"), eq(10L));
        // the password went to the job slot only, and is nowhere else
        assertEquals(PASS, runSecrets.get(0));
        assertFalse(everythingStored(), everythingStored().contains(PASS));
        assertTrue(runRequests.get(0), runRequests.get(0).startsWith("directory.join {"));
        assertTrue(runRequests.get(0), runRequests.get(0).contains("svc-join"));
        // the preflight request file written to the guest is not secret and lists the controllers
        AgentPayload pre = executed.get(0);
        assertEquals("preflight", pre.argv.get(1));
        assertTrue(new String(pre.writes.get(0).content).contains("10.0.0.2"));
        assertFalse(new String(pre.writes.get(0).content).contains(PASS));
    }

    @Test
    public void aFailedPreflightStopsBeforeThePasswordIsUsedAndRestoresTheState() throws Exception {
        preflightOutput = BAD;
        service.join(joinCmd());

        verify(jobs, never()).secretOf(anyLong());
        verify(agent, never()).executeWithSecretFile(anyLong(), any(), anyString(), anyString());
        verify(servers).updateDirectory(SERVER, "not_joined", null, null, null, null);
        verify(servers, never()).updateDirectory(eq(SERVER), eq("failed"), any(), any(), any(), any());
        verify(directory).saveTest(eq(SERVER), contains("timed out"));
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.JOIN.FAILED"), contains("Preflight failed, nothing was changed"), eq(10L));
    }

    @Test
    public void aFailedJoinMarksTheServerFailedAndScrubsThePasswordFromTheError() throws Exception {
        secretFailure = new GuestAgentException("net ads join failed for " + PASS);
        service.join(joinCmd());

        verify(servers).updateDirectory(SERVER, "failed", "corp.example.com", null, "OU=Servers,DC=corp,DC=example,DC=com", null);
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.JOIN.FAILED"), contains("net ads join failed for ***"), eq(10L));
        verify(directory, never()).setAdminGroup(anyLong(), any());
        assertFalse(everythingStored().contains(PASS));
    }

    @Test
    public void aReJoinOfAJoinedServerIsAllowedAndAFailedPreflightKeepsItJoined() {
        joined();
        preflightOutput = BAD;
        service.join(joinCmd());
        verify(servers).updateDirectory(SERVER, "joined", "corp.example.com", "CORP", "OU=Servers", "fs01.corp.example.com");
    }

    @Test
    public void ifTheApplyAfterTheJoinFailsTheJoinStillStands() throws Exception {
        when(agent.converge(any(FileServer.class), anyLong(), any(FileServerFlavor.class))).thenThrow(new GuestAgentException("agent busy"));
        service.join(joinCmd());
        verify(servers).updateDirectory(SERVER, "joined", "corp.example.com", "CORP", "OU=Servers,DC=corp,DC=example,DC=com", "fs01.corp.example.com");
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.JOIN.APPLY.FAILED"), contains("agent busy"), eq(10L));
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.JOIN.DONE"), anyString(), any());
    }

    @Test
    public void aJoinThatDidNotReportNamesFallsBackToHostAndRealm() throws Exception {
        when(agent.executeWithSecretFile(eq(VM), any(AgentPayload.class), anyString(), anyString())).thenReturn("not json");
        service.join(joinCmd());
        verify(servers).updateDirectory(SERVER, "joined", "corp.example.com", null, "OU=Servers,DC=corp,DC=example,DC=com", "fs01.corp.example.com");
    }

    @Test
    public void ifTheJobNeverStartsTheResponseIsQueuedWithoutAnId() {
        when(worker.submit(any(Runnable.class))).thenReturn(null);
        FileServerJobResponse r = service.join(joinCmd());
        assertNull(ReflectionTestUtils.getField(r, "id"));
    }

    @Test
    public void joinRefusalsChangeNothing() throws Exception {
        server.directoryState = "joining";
        assertEquals(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, assertThrows(ServerApiException.class, () -> service.join(joinCmd())).getErrorCode());
        server.directoryState = "not_joined";

        when(fs.getState()).thenReturn(SharedFS.State.Stopped);
        assertThrows(ServerApiException.class, () -> service.join(joinCmd()));
        when(fs.getState()).thenReturn(SharedFS.State.Ready);

        server.dnsServers = null;
        assertEquals(ApiErrorCode.PARAM_ERROR, assertThrows(ServerApiException.class, () -> service.join(joinCmd())).getErrorCode());
        server.dnsServers = "10.0.0.1";

        JoinFileServerDomainCmd bad = joinCmd();
        when(bad.getRealm()).thenReturn("corp");
        assertEquals(ApiErrorCode.PARAM_ERROR, assertThrows(ServerApiException.class, () -> service.join(bad)).getErrorCode());
        JoinFileServerDomainCmd noPassword = joinCmd();
        when(noPassword.getPassword()).thenReturn("");
        assertThrows(ServerApiException.class, () -> service.join(noPassword));

        doAnswer(inv -> {
            throw new com.cloud.exception.PermissionDeniedException("read-only");
        }).when(access).requireManage(any(), anyLong());
        assertThrows(com.cloud.exception.PermissionDeniedException.class, () -> service.join(joinCmd()));

        verify(servers, never()).updateDirectory(anyLong(), anyString(), any(), any(), any(), any());
        verify(worker, never()).submit(any(Runnable.class));
        assertNotNull(history);
    }

    // ---------------------------------------------------------------- leave

    @Test
    public void leaveWithCredentialsRemovesTheComputerObjectAndForgetsTheDirectory() throws Exception {
        joined();
        FileServerJobResponse r = service.leave(leaveCmd("svc-join", PASS));

        assertEquals("job-1", ReflectionTestUtils.getField(r, "id"));
        verify(agent).executeWithSecretFile(eq(VM), any(AgentPayload.class), eq("/run/fsagent/leave.secret"), eq(PASS));
        verify(servers).updateDirectory(SERVER, "not_joined", null, null, null, null);
        verify(directory).clear(SERVER);
        assertEquals(PASS, runSecrets.get(0));
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.LEAVE.DONE"), contains("computerObjectRemoved\":true"), eq(10L));
        assertFalse(everythingStored().contains(PASS));
    }

    @Test
    public void leaveWithoutCredentialsLeavesLocallyAndSaysTheObjectStays() throws Exception {
        joined();
        leaveOutput = "{\"computerObjectRemoved\":false,\"warning\":\"no credentials\"}";
        service.leave(leaveCmd(null, null));

        verify(agent, never()).executeWithSecretFile(anyLong(), any(), anyString(), anyString());
        assertNull(runSecrets.get(0));
        assertEquals("leave", executed.get(0).argv.get(1));
        assertTrue(new String(executed.get(0).writes.get(0).content).contains("\"username\":null"));
        verify(servers).updateDirectory(SERVER, "not_joined", null, null, null, null);
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.LEAVE.DONE"), contains("still in your directory"), eq(10L));
    }

    @Test
    public void aFailedLeaveKeepsTheDirectoryAndScrubsThePassword() throws Exception {
        joined();
        secretFailure = new GuestAgentException("access denied for " + PASS);
        service.leave(leaveCmd("svc-join", PASS));

        verify(servers, never()).updateDirectory(anyLong(), anyString(), any(), any(), any(), any());
        verify(directory, never()).clear(anyLong());
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.LEAVE.FAILED"), contains("access denied for ***"), eq(10L));
        assertFalse(everythingStored().contains(PASS));
    }

    @Test
    public void leaveRefusals() {
        assertThrows("not joined", ServerApiException.class, () -> service.leave(leaveCmd(null, null)));
        joined();
        assertEquals(ApiErrorCode.PARAM_ERROR, assertThrows("user without password", ServerApiException.class, () -> service.leave(leaveCmd("svc", null))).getErrorCode());
        assertEquals(ApiErrorCode.PARAM_ERROR, assertThrows("password without user", ServerApiException.class, () -> service.leave(leaveCmd(null, PASS))).getErrorCode());
        server.directoryState = "joining";
        assertThrows(ServerApiException.class, () -> service.leave(leaveCmd(null, null)));
        verify(worker, never()).submit(any(Runnable.class));
    }

    // ---------------------------------------------------------------- test

    @Test
    public void testOfAJoinedServerWithOneControllerDownReportsDegradedAndRecordsIt() {
        joined();
        preflightOutput = DC2_DOWN;
        DirectoryTestResponse r = service.test(testCmd(null));

        assertFalse(r.getClass().getName(), (Boolean) ReflectionTestUtils.getField(r, "passed"));
        assertEquals("degraded", ReflectionTestUtils.getField(r, "directoryState"));
        assertEquals("fs-uuid", ReflectionTestUtils.getField(r, "fileServerId"));
        assertEquals(4, ((List<?>) ReflectionTestUtils.getField(r, "checks")).size());
        verify(servers).updateDirectory(SERVER, "degraded", "corp.example.com", "CORP", "OU=Servers", "fs01.corp.example.com");
        verify(directory).saveTest(eq(SERVER), contains("timed out"));
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.TEST"), contains("2 of 4 checks failed"), eq(10L));
        assertTrue(runRequests.get(0).contains("\"joined\":true"));
    }

    @Test
    public void testOfAnUnjoinedServerUsesTheGivenRealmAndChangesNoState() {
        DirectoryTestResponse r = service.test(testCmd("Corp.Example.com"));
        assertTrue((Boolean) ReflectionTestUtils.getField(r, "passed"));
        assertEquals("not_joined", ReflectionTestUtils.getField(r, "directoryState"));
        verify(servers, never()).updateDirectory(anyLong(), anyString(), any(), any(), any(), any());
        assertTrue(runRequests.get(0), runRequests.get(0).contains("\"realm\":\"corp.example.com\"") && runRequests.get(0).contains("\"joined\":false"));
    }

    @Test
    public void aRecoveredJoinedServerGoesBackToJoined() {
        joined();
        server.directoryState = "unreachable";
        DirectoryTestResponse r = service.test(testCmd(null));
        assertEquals("joined", ReflectionTestUtils.getField(r, "directoryState"));
        verify(servers).updateDirectory(SERVER, "joined", "corp.example.com", "CORP", "OU=Servers", "fs01.corp.example.com");
    }

    @Test
    public void testNeedsARealmWhenNothingIsJoinedAndFailsCleanlyWhenTheAgentDoes() throws Exception {
        assertEquals(ApiErrorCode.PARAM_ERROR, assertThrows(ServerApiException.class, () -> service.test(testCmd(null))).getErrorCode());
        preflightOutput = "garbage";
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.test(testCmd("corp.example.com")));
        assertEquals(ApiErrorCode.INTERNAL_ERROR, e.getErrorCode());
        verify(history).record(eq(SERVER), isNull(), eq("DIRECTORY.TEST.FAILED"), anyString(), any());
        server.directoryState = "joining";
        assertThrows(ServerApiException.class, () -> service.test(testCmd("corp.example.com")));
    }

    @Test
    public void scrubRemovesTheSecretAndSecretShapedValues() {
        assertEquals("a *** b", DirectoryServiceImpl.scrub("a " + PASS + " b", PASS));
        assertEquals("", DirectoryServiceImpl.scrub(null, PASS));
        assertEquals("abc", DirectoryServiceImpl.scrub("abc", "abc".substring(0, 2)));
        assertTrue(DirectoryServiceImpl.scrub("password=hunter2", null).contains("***"));
    }
}
