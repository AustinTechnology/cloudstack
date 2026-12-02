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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAccess;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.CreateFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.DeleteFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.ListFileSharesCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.UpdateFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.response.FileShareResponse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.exception.CloudRuntimeException;

public class FileShareServiceImplTest {
    private static final long SFS = 21L;
    private static final long SERVER = 5L;
    private static final String OK_STATUS = "{\"shares\":[{\"name\":\"Finance\",\"state\":\"ok\",\"usedBytes\":1048576,\"quotaBytes\":null}]}";

    private MockedStatic<CallContext> callContextMocked;
    private FileShareServiceImpl service;
    private SharedFSDao sharedFSDao;
    private FileServerStore servers;
    private HistoryStore history;
    private FileSharesAccess access;
    private FileServerAgent agent;
    private ShareStore shares;
    private SharedFSVO fs;
    private FileServer server;

    @Before
    public void setUp() {
        callContextMocked = mockStatic(CallContext.class);
        CallContext ctx = mock(CallContext.class);
        Account caller = mock(Account.class);
        when(caller.getId()).thenReturn(9L);
        when(ctx.getCallingAccount()).thenReturn(caller);
        when(ctx.getCallingUserId()).thenReturn(10L);
        callContextMocked.when(CallContext::current).thenReturn(ctx);

        service = new FileShareServiceImpl();
        sharedFSDao = mock(SharedFSDao.class);
        servers = mock(FileServerStore.class);
        history = mock(HistoryStore.class);
        access = mock(FileSharesAccess.class);
        agent = mock(FileServerAgent.class);
        shares = mock(ShareStore.class);
        AccountManager accountMgr = mock(AccountManager.class);
        DomainDao domainDao = mock(DomainDao.class);
        for (Object[] f : new Object[][] {{"sharedFSDao", sharedFSDao}, {"accountMgr", accountMgr}, {"domainDao", domainDao}, {"servers", servers}, {"history", history},
                {"access", access}, {"agent", agent}, {"shares", shares}}) {
            ReflectionTestUtils.setField(service, (String) f[0], f[1]);
        }

        fs = mock(SharedFSVO.class);
        when(fs.getId()).thenReturn(SFS);
        when(fs.getUuid()).thenReturn("fs-uuid");
        when(fs.getName()).thenReturn("files");
        when(fs.getState()).thenReturn(SharedFS.State.Ready);
        when(fs.getVmId()).thenReturn(99L);
        when(fs.getDomainId()).thenReturn(7L);
        when(fs.getAccountId()).thenReturn(3L);
        when(sharedFSDao.findById(SFS)).thenReturn(fs);
        server = new FileServer();
        server.id = SERVER;
        server.sharedFsId = SFS;
        server.hostname = "FS01";
        server.fqdn = "fs01.corp.example";
        server.directoryState = "joined";
        server.capacityBytes = 100L << 30;
        server.lastStatusJson = OK_STATUS;
        when(servers.findBySharedFs(SFS)).thenReturn(server);
        when(servers.findById(SERVER)).thenReturn(server);
        FileServerFlavor flavor = mock(FileServerFlavor.class);
        when(agent.requireFlavor(server)).thenReturn(flavor);
        DomainVO domain = mock(DomainVO.class);
        when(domain.getUuid()).thenReturn("dom-uuid");
        when(domain.getName()).thenReturn("Corp");
        when(domainDao.findByIdIncludingRemoved(7L)).thenReturn(domain);
        when(shares.countForServer(SERVER)).thenReturn(0L);
        doAnswer(inv -> {
            FileShare s = inv.getArgument(0);
            s.id = 11;
            s.uuid = "share-uuid";
            return s;
        }).when(shares).insert(any(FileShare.class));
    }

    @After
    public void tearDown() {
        callContextMocked.close();
    }

    private CreateFileShareCmd createCmd(String name) {
        CreateFileShareCmd cmd = new CreateFileShareCmd();
        set(cmd, "fileServerId", SFS);
        set(cmd, "name", name);
        return cmd;
    }

    private FileShare existing(String state, Long quota) {
        FileShare s = new FileShare();
        s.id = 11;
        s.uuid = "share-uuid";
        s.serverId = SERVER;
        s.name = "Finance";
        s.path = "/srv/shares/Finance";
        s.state = state;
        s.quotaBytes = quota;
        s.description = "old";
        s.aclGeneration = 4;
        when(shares.findByUuid("share-uuid")).thenReturn(s);
        return s;
    }

    // ------------------------------------------------------------------ create

    @Test
    public void createRunsOneJobMarksTheShareReadyAndWritesHistory() {
        CreateFileShareCmd cmd = createCmd("Finance");
        FileShareResponse r = service.create(cmd);

        ArgumentCaptor<FileShare> inserted = ArgumentCaptor.forClass(FileShare.class);
        verify(shares).insert(inserted.capture());
        assertEquals("/srv/shares/Finance", inserted.getValue().path);
        assertTrue("access based enumeration defaults on", inserted.getValue().abe);
        assertEquals(List.of("Domain Admins"), inserted.getValue().acl.fullControl);
        verify(access).requireManage(any(Account.class), eq(7L));
        verify(agent).run(eq(SERVER), eq("share.create"), contains("Finance"), eq(10L), isNull(), any());
        verify(shares).setState(11, FileShare.READY);
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.CREATE"), anyString(), eq(10L));
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.CREATE.DONE"), anyString(), eq(10L));
        assertNotNull(r);
    }

    @Test
    public void createKeepsTheSuppliedListsAndQuota() {
        CreateFileShareCmd cmd = createCmd("Finance");
        set(cmd, "fullControl", "CORP\\Finance Admins");
        set(cmd, "change", "Finance Staff");
        set(cmd, "read", "Auditors");
        set(cmd, "quotaBytes", 5L << 30);
        set(cmd, "abe", false);
        service.create(cmd);
        ArgumentCaptor<FileShare> inserted = ArgumentCaptor.forClass(FileShare.class);
        verify(shares).insert(inserted.capture());
        FileShare s = inserted.getValue();
        assertEquals(List.of("CORP\\Finance Admins"), s.acl.fullControl);
        assertEquals(List.of("Finance Staff"), s.acl.change);
        assertEquals(List.of("Auditors"), s.acl.read);
        assertEquals(Long.valueOf(5L << 30), s.quotaBytes);
        assertEquals(false, s.abe);
    }

    @Test
    public void createNeedsADirectoryJoinFirst() {
        server.directoryState = "not_joined";
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        assertTrue(e.getMessage(), e.getMessage().contains("Join the file server"));
        verify(shares, never()).insert(any(FileShare.class));
        verify(agent, never()).run(anyLong(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    public void createNeedsARunningServer() {
        when(fs.getState()).thenReturn(SharedFS.State.Stopped);
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        assertTrue(e.getMessage(), e.getMessage().contains("must be running"));
        verify(shares, never()).insert(any(FileShare.class));
    }

    @Test
    public void createRefusesABadNameOrQuotaBeforeWritingAnything() {
        assertThrows(ServerApiException.class, () -> service.create(createCmd("bad name")));
        CreateFileShareCmd big = createCmd("Finance");
        set(big, "quotaBytes", 200L << 30);
        assertThrows(ServerApiException.class, () -> service.create(big));
        CreateFileShareCmd overlap = createCmd("Finance");
        set(overlap, "fullControl", "A");
        set(overlap, "read", "A");
        assertThrows(ServerApiException.class, () -> service.create(overlap));
        verify(shares, never()).insert(any(FileShare.class));
    }

    @Test
    public void createRefusesADuplicateNameAndAFullServer() {
        FileShare dup = existing(FileShare.READY, null);
        when(shares.findByName(SERVER, "Finance")).thenReturn(dup);
        assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        when(shares.findByName(SERVER, "Finance")).thenReturn(null);
        when(shares.countForServer(SERVER)).thenReturn((long) ShareRules.MAX_SHARES_PER_SERVER);
        assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        verify(shares, never()).insert(any(FileShare.class));
    }

    @Test
    public void aRacingDuplicateInsertIsReportedAsADuplicate() {
        doThrow(new CloudRuntimeException("Duplicate entry")).when(shares).insert(any(FileShare.class));
        FileShare dup = existing(FileShare.READY, null);
        when(shares.findByName(SERVER, "Finance")).thenReturn(null, dup);
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        assertTrue(e.getMessage(), e.getMessage().contains("already has a share"));
    }

    @Test
    public void aCustomerWithoutManageRightsChangesNothing() {
        doThrow(new PermissionDeniedException(FileSharesAccess.DISABLED)).when(access).requireManage(any(Account.class), anyLong());
        assertThrows(PermissionDeniedException.class, () -> service.create(createCmd("Finance")));
        verify(shares, never()).insert(any(FileShare.class));
        verify(agent, never()).run(anyLong(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    public void createFailsWhenTheAgentDoesNotReportTheShare() {
        server.lastStatusJson = "{\"shares\":[]}";
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        assertTrue(e.getMessage(), e.getMessage().contains("did not report"));
        verify(shares).setState(11, FileShare.FAILED);
        verify(shares, never()).setState(11, FileShare.READY);
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.CREATE.FAILED"), anyString(), eq(10L));
    }

    @Test
    public void createFailsWithTheAgentsReasonWhenItReportsAnError() {
        server.lastStatusJson = "{\"shares\":[{\"name\":\"Finance\",\"state\":\"error\",\"error\":\"cannot resolve group Auditors\"}]}";
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        assertTrue(e.getMessage(), e.getMessage().contains("cannot resolve group Auditors"));
        verify(shares).setState(11, FileShare.FAILED);
    }

    @Test
    public void createFailsWhenTheJobFails() {
        doThrow(new CloudRuntimeException("File server job share.create timed out")).when(agent).run(anyLong(), anyString(), anyString(), any(), any(), any());
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.create(createCmd("Finance")));
        assertTrue(e.getMessage(), e.getMessage().contains("timed out"));
        verify(shares).setState(11, FileShare.FAILED);
    }

    // ------------------------------------------------------------------ update

    private UpdateFileShareCmd updateCmd() {
        UpdateFileShareCmd cmd = new UpdateFileShareCmd();
        set(cmd, "id", "share-uuid");
        return cmd;
    }

    @Test
    public void updateChangesQuotaAndRecordsIt() {
        existing(FileShare.READY, null);
        UpdateFileShareCmd cmd = updateCmd();
        set(cmd, "quotaBytes", 5L << 30);
        FileShareResponse r = service.update(cmd);
        verify(shares).updateSettings(eq(11L), eq("old"), eq(true), eq(5L << 30), anyString(), eq(4));
        verify(agent).run(eq(SERVER), eq("share.update"), anyString(), eq(10L), isNull(), any());
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.UPDATE"), contains("quota none to"), eq(10L));
        assertTrue(r != null);
    }

    @Test
    public void quotaZeroRemovesTheQuota() {
        existing(FileShare.READY, 5L << 30);
        UpdateFileShareCmd cmd = updateCmd();
        set(cmd, "quotaBytes", 0L);
        service.update(cmd);
        verify(shares).updateSettings(eq(11L), eq("old"), eq(true), isNull(), anyString(), eq(4));
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.UPDATE"), contains("quota removed"), eq(10L));
    }

    @Test
    public void aQuotaBelowCurrentUseIsRefused() {
        existing(FileShare.READY, null);
        server.lastStatusJson = "{\"shares\":[{\"name\":\"Finance\",\"state\":\"ok\",\"usedBytes\":" + (10L << 20) + "}]}";
        UpdateFileShareCmd cmd = updateCmd();
        set(cmd, "quotaBytes", 2L << 20);
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.update(cmd));
        assertTrue(e.getMessage(), e.getMessage().contains("already uses"));
        verify(shares, never()).updateSettings(anyLong(), any(), anyBoolean(), any(), any(), anyInt());
    }

    @Test
    public void suppliedListsBumpTheAclGenerationAndKeepTheOthers() {
        FileShare s = existing(FileShare.READY, null);
        s.acl = new Acl(List.of("Domain Admins"), List.of("Staff"), List.of());
        UpdateFileShareCmd cmd = updateCmd();
        set(cmd, "read", "Auditors");
        service.update(cmd);
        ArgumentCaptor<String> acl = ArgumentCaptor.forClass(String.class);
        verify(shares).updateSettings(eq(11L), any(), eq(true), isNull(), acl.capture(), eq(5));
        Acl stored = Acl.fromJson(acl.getValue());
        assertEquals(List.of("Domain Admins"), stored.fullControl);
        assertEquals(List.of("Staff"), stored.change);
        assertEquals(List.of("Auditors"), stored.read);
    }

    @Test
    public void updateGoesBackToTheOldSettingsWhenTheAgentRefusesThem() {
        FileShare s = existing(FileShare.READY, 5L << 30);
        server.lastStatusJson = "{\"shares\":[{\"name\":\"Finance\",\"state\":\"error\",\"error\":\"btrfs qgroup failed\"}]}";
        UpdateFileShareCmd cmd = updateCmd();
        set(cmd, "quotaBytes", 6L << 30);
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.update(cmd));
        assertTrue(e.getMessage(), e.getMessage().contains("btrfs qgroup failed"));
        verify(shares, times(2)).updateSettings(anyLong(), any(), anyBoolean(), any(), any(), anyInt());
        verify(shares).updateSettings(eq(11L), eq("old"), eq(true), eq(5L << 30), anyString(), eq(4));
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.UPDATE.FAILED"), anyString(), eq(10L));
        assertEquals(Long.valueOf(5L << 30), s.quotaBytes);
    }

    @Test
    public void updateWithNothingToChangeOrOnAShareThatIsNotReadyIsRefused() {
        existing(FileShare.READY, null);
        assertThrows(ServerApiException.class, () -> service.update(updateCmd()));
        existing(FileShare.FAILED, null);
        UpdateFileShareCmd cmd = updateCmd();
        set(cmd, "abe", false);
        assertThrows(ServerApiException.class, () -> service.update(cmd));
        verify(agent, never()).run(anyLong(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    public void updateOfAnUnknownShareIsRefused() {
        UpdateFileShareCmd cmd = new UpdateFileShareCmd();
        set(cmd, "id", "nope");
        assertThrows(ServerApiException.class, () -> service.update(cmd));
    }

    // ------------------------------------------------------------------ delete

    private DeleteFileShareCmd deleteCmd() {
        DeleteFileShareCmd cmd = new DeleteFileShareCmd();
        set(cmd, "id", "share-uuid");
        return cmd;
    }

    @Test
    public void deleteMarksDeletingRunsTheJobAndRemovesTheRowWhenTheShareIsGone() {
        existing(FileShare.READY, null);
        server.lastStatusJson = "{\"shares\":[]}";
        service.delete(deleteCmd());
        verify(shares).setState(11, FileShare.DELETING);
        verify(agent).run(eq(SERVER), eq("share.delete"), contains("Finance"), eq(10L), isNull(), any());
        verify(shares).markRemoved(11);
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.DELETE.DONE"), anyString(), eq(10L));
    }

    @Test
    public void deleteKeepsTheRowInStateDeletingWhenTheShareIsStillThere() {
        existing(FileShare.READY, null);
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.delete(deleteCmd()));
        assertTrue(e.getMessage(), e.getMessage().contains("still reports"));
        verify(shares, never()).markRemoved(anyLong());
        verify(shares, never()).setState(11, FileShare.READY);
        verify(history).record(eq(SERVER), eq(11L), eq("SHARE.DELETE.FAILED"), anyString(), eq(10L));
    }

    @Test
    public void deleteNeedsARunningServerAndManageRights() {
        existing(FileShare.READY, null);
        when(fs.getState()).thenReturn(SharedFS.State.Stopped);
        assertThrows(ServerApiException.class, () -> service.delete(deleteCmd()));
        when(fs.getState()).thenReturn(SharedFS.State.Ready);
        doThrow(new PermissionDeniedException("no")).when(access).requireManage(any(Account.class), anyLong());
        assertThrows(PermissionDeniedException.class, () -> service.delete(deleteCmd()));
        verify(shares, never()).setState(anyLong(), anyString());
    }

    // ------------------------------------------------------------------ list

    @Test
    public void listOfOneServerShowsUseFromTheLastStatusAndTheUncPath() {
        FileShare s = existing(FileShare.READY, 5L << 30);
        ListFileSharesCmd cmd = new ListFileSharesCmd();
        set(cmd, "fileServerId", SFS);
        when(shares.list(isNull(), isNull(), eq(SERVER), isNull(), isNull(), anyLong(), anyLong())).thenReturn(List.of(s));
        when(shares.count(isNull(), isNull(), eq(SERVER), isNull(), isNull())).thenReturn(1L);
        ListResponse<FileShareResponse> page = service.list(cmd);
        assertEquals(Integer.valueOf(1), page.getCount());
        FileShareResponse r = page.getResponses().get(0);
        assertEquals("share-uuid", ReflectionTestUtils.getField(r, "id"));
        assertEquals("\\\\fs01.corp.example\\Finance", ReflectionTestUtils.getField(r, "uncPath"));
        assertEquals(Long.valueOf(1048576), ReflectionTestUtils.getField(r, "usedBytes"));
        assertEquals(Long.valueOf(5L << 30), ReflectionTestUtils.getField(r, "quotaBytes"));
        assertEquals("fs-uuid", ReflectionTestUtils.getField(r, "fileServerId"));
        assertEquals("Corp", ReflectionTestUtils.getField(r, "domain"));
        assertNull(ReflectionTestUtils.getField(r, "error"));
        verify(access, never()).visibleDomainIds(any(Account.class));
    }

    @Test
    public void listWithoutAServerIsScopedToWhatTheCallerMaySee() {
        when(access.visibleDomainIds(any(Account.class))).thenReturn(List.of(7L));
        when(access.restrictToAccount(any(Account.class))).thenReturn(9L);
        ListFileSharesCmd cmd = new ListFileSharesCmd();
        FileShare s = existing(FileShare.READY, null);
        when(shares.list(eq(List.of(7L)), eq(9L), isNull(), isNull(), isNull(), anyLong(), anyLong())).thenReturn(List.of(s));
        when(shares.count(eq(List.of(7L)), eq(9L), isNull(), isNull(), isNull())).thenReturn(1L);
        assertEquals(1, service.list(cmd).getResponses().size());
        verify(shares, atLeastOnce()).list(eq(List.of(7L)), eq(9L), isNull(), isNull(), isNull(), anyLong(), anyLong());
    }

    private static void set(Object cmd, String field, Object value) {
        ReflectionTestUtils.setField(cmd, field, value);
    }

    private static boolean anyBoolean() {
        return org.mockito.ArgumentMatchers.anyBoolean();
    }
}
