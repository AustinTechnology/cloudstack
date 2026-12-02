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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerService;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAccess;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.CreateFileServerSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.DeleteFileServerSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.RestoreFileShareFromSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.UpdateFileServerSnapshotPolicyCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotPolicyResponse;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileShareRestoreResponse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;

public class FileServerSnapshotServiceImplTest {
    private FileServerSnapshotServiceImpl service;
    private SharedFSDao sharedFSDao;
    private AccountManager accountMgr;
    private FileServerStore servers;
    private SnapshotStore store;
    private SnapshotEngine engine;
    private HistoryStore history;
    private FileSharesAccess access;
    private FileServerService fileServerService;
    private Account caller;
    private FileServer server;
    private SharedFSVO fs;

    @Before
    public void setUp() {
        service = new FileServerSnapshotServiceImpl() {
            @Override
            int maxKeep(long domainId) {
                return 60;
            }
        };
        sharedFSDao = mock(SharedFSDao.class);
        accountMgr = mock(AccountManager.class);
        servers = mock(FileServerStore.class);
        store = mock(SnapshotStore.class);
        engine = mock(SnapshotEngine.class);
        history = mock(HistoryStore.class);
        access = mock(FileSharesAccess.class);
        fileServerService = mock(FileServerService.class);
        ReflectionTestUtils.setField(service, "sharedFSDao", sharedFSDao);
        ReflectionTestUtils.setField(service, "accountMgr", accountMgr);
        ReflectionTestUtils.setField(service, "servers", servers);
        ReflectionTestUtils.setField(service, "store", store);
        ReflectionTestUtils.setField(service, "engine", engine);
        ReflectionTestUtils.setField(service, "history", history);
        ReflectionTestUtils.setField(service, "access", access);
        ReflectionTestUtils.setField(service, "fileServerService", fileServerService);

        caller = mock(Account.class);
        when(caller.getId()).thenReturn(3L);
        User user = mock(User.class);
        when(user.getId()).thenReturn(4L);
        CallContext.register(user, caller);

        server = new FileServer();
        server.id = 5;
        server.uuid = "srv";
        server.sharedFsId = 11;
        server.created = Instant.parse("2026-11-01T00:00:00Z");
        fs = mock(SharedFSVO.class);
        when(fs.getId()).thenReturn(11L);
        when(fs.getUuid()).thenReturn("fs-uuid");
        when(fs.getName()).thenReturn("files");
        when(fs.getDomainId()).thenReturn(2L);
        when(fs.getVmId()).thenReturn(77L);
        when(fs.getState()).thenReturn(SharedFS.State.Ready);
        when(sharedFSDao.findById(11L)).thenReturn(fs);
        when(servers.findBySharedFs(11L)).thenReturn(server);
        when(servers.findById(5L)).thenReturn(server);
        when(store.policy(5L)).thenReturn(SnapshotPolicy.defaults());
    }

    @After
    public void tearDown() {
        CallContext.unregister();
    }

    private static CreateFileServerSnapshotCmd createCmd(Long fileServerId) {
        CreateFileServerSnapshotCmd c = new CreateFileServerSnapshotCmd();
        ReflectionTestUtils.setField(c, "fileServerId", fileServerId);
        ReflectionTestUtils.setField(c, "description", "before the audit");
        return c;
    }

    @Test
    public void sixCommandsAndTheMaxKeepKeyAreExposed() {
        assertEquals(6, service.getCommands().size());
        assertEquals(1, service.getConfigKeys().length);
        assertEquals("fileshares.snapshot.max.keep", service.getConfigKeys()[0].key());
    }

    @Test
    public void aManualSnapshotNeedsTheManageRightAndARunningServer() {
        FileSnapshot n = new FileSnapshot();
        n.uuid = "snap";
        n.token = "@GMT-2026.12.02-00.00.00";
        n.kind = FileSnapshot.MANUAL;
        n.state = FileSnapshot.READY;
        n.created = Instant.now();
        when(engine.create(eq(server), eq(77L), eq(FileSnapshot.MANUAL), eq("before the audit"), eq(4L), any())).thenReturn(n);
        assertTrue(service.create(createCmd(11L)) != null);
        verify(access).requireManage(caller, 2L);
        verify(engine).create(eq(server), eq(77L), eq(FileSnapshot.MANUAL), eq("before the audit"), eq(4L), any());

        doThrow(new PermissionDeniedException("Only a Domain Admin can change a file server")).when(access).requireManage(caller, 2L);
        assertThrows(PermissionDeniedException.class, () -> service.create(createCmd(11L)));
    }

    @Test
    public void aStoppedServerIsRefusedBeforeTheGuestIsTouched() {
        when(fs.getState()).thenReturn(SharedFS.State.Stopped);
        assertThrows(ServerApiException.class, () -> service.create(createCmd(11L)));
        verify(engine, never()).create(any(), anyLong(), any(), any(), any(), any());
    }

    @Test
    public void aStrangersServerIsNotFoundForThem() {
        assertThrows(ServerApiException.class, () -> service.create(createCmd(99L)));
    }

    @Test
    public void thePolicyUpdateIsValidatedStoredRecordedAndTheOldSnapshotsArePrunedInTheBackground() {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        ReflectionTestUtils.setField(service, "executor", executor);
        UpdateFileServerSnapshotPolicyCmd cmd = new UpdateFileServerSnapshotPolicyCmd();
        ReflectionTestUtils.setField(cmd, "fileServerId", 11L);
        ReflectionTestUtils.setField(cmd, "keepHourly", 6);
        ReflectionTestUtils.setField(cmd, "hours", "8,16");
        FileServerSnapshotPolicyResponse r = service.updatePolicy(cmd);
        verify(store).savePolicy(eq(5L), any(SnapshotPolicy.class), eq(4L));
        verify(history).record(eq(5L), any(), eq("SNAPSHOT.POLICY"), any(), eq(4L));
        verify(fileServerService).resyncAsync(11L);
        verify(executor).submit(any(Runnable.class));
        assertTrue(r != null);

        ReflectionTestUtils.setField(cmd, "keepHourly", 400);
        assertThrows(ServerApiException.class, () -> service.updatePolicy(cmd));
    }

    @Test
    public void restoreChecksShareSnapshotAndPathThenCopiesIntoANewFolder() {
        SnapshotStore.ShareRef share = new SnapshotStore.ShareRef();
        share.id = 8;
        share.uuid = "share-uuid";
        share.serverId = 5;
        share.name = "finance";
        share.state = "ready";
        FileSnapshot snap = new FileSnapshot();
        snap.uuid = "snap";
        snap.serverId = 5;
        snap.token = "@GMT-2026.12.01-00.00.00";
        snap.state = FileSnapshot.READY;
        when(store.findShare("share-uuid")).thenReturn(share);
        when(store.findByUuid("snap")).thenReturn(snap);
        when(engine.restore(eq(server), eq(77L), eq(share), eq(snap), eq("Reports"), any(), eq(4L), any())).thenReturn(restored("Restored-20261202-110405"));

        RestoreFileShareFromSnapshotCmd cmd = new RestoreFileShareFromSnapshotCmd();
        ReflectionTestUtils.setField(cmd, "shareId", "share-uuid");
        ReflectionTestUtils.setField(cmd, "snapshotId", "snap");
        ReflectionTestUtils.setField(cmd, "path", "\\Reports\\");
        FileShareRestoreResponse r = service.restore(cmd);
        assertTrue(r != null);

        ReflectionTestUtils.setField(cmd, "path", "../secrets");
        assertThrows(ServerApiException.class, () -> service.restore(cmd));

        ReflectionTestUtils.setField(cmd, "path", null);
        snap.serverId = 6;
        assertThrows("a snapshot of another server", ServerApiException.class, () -> service.restore(cmd));
        snap.serverId = 5;
        snap.state = FileSnapshot.DELETING;
        assertThrows(ServerApiException.class, () -> service.restore(cmd));
        snap.state = FileSnapshot.READY;
        share.state = "creating";
        assertThrows(ServerApiException.class, () -> service.restore(cmd));
    }

    private static SnapshotEngine.Restored restored(String folder) {
        return new SnapshotEngine.Restored(folder, "{}");
    }

    @Test
    public void deletingASnapshotThatIsStillBeingCreatedIsRefused() {
        FileSnapshot snap = new FileSnapshot();
        snap.uuid = "snap";
        snap.serverId = 5;
        snap.state = FileSnapshot.CREATING;
        when(store.findByUuid("snap")).thenReturn(snap);
        DeleteFileServerSnapshotCmd cmd = new DeleteFileServerSnapshotCmd();
        ReflectionTestUtils.setField(cmd, "id", "snap");
        assertThrows(ServerApiException.class, () -> service.delete(cmd));
        verify(engine, never()).delete(any(), anyLong(), any(), any());
    }

    @Test
    public void theTickTakesOnlyDueSnapshotsOfRunningServers() {
        SnapshotStore.Candidate due = new SnapshotStore.Candidate();
        due.serverId = 5;
        due.sharedFsId = 11;
        due.serverCreated = Instant.parse("2026-11-01T00:00:00Z");
        due.policy = SnapshotPolicy.defaults();
        SnapshotStore.Candidate notDue = new SnapshotStore.Candidate();
        notDue.serverId = 6;
        notDue.sharedFsId = 12;
        notDue.serverCreated = Instant.parse("2026-11-01T00:00:00Z");
        notDue.policy = SnapshotPolicy.defaults();
        Instant now = Instant.parse("2026-12-02T04:05:00Z");
        when(store.candidates()).thenReturn(List.of(due, notDue));
        when(store.lastScheduledAttempts()).thenReturn(Map.of(6L, Instant.parse("2026-12-02T04:00:01Z"), 5L, Instant.parse("2026-12-01T09:00:00Z")));
        service.tick(now);
        verify(engine).runScheduled(eq(server), eq(77L), eq(due.policy), eq(60), eq(now));
        verify(engine, times(1)).runScheduled(any(), anyLong(), any(), anyInt(), any());
    }
}
