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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.EnumSet;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSLifeCycle.Operation;
import org.apache.cloudstack.storage.sharedfs.SharedFSProvider;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.dc.DataCenter;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.service.ServiceOfferingVO;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.user.Account;
import com.cloud.utils.exception.CloudRuntimeException;

public class SmbGatewaySharedFSLifeCycleTest {
    private MockedStatic<CallContext> callContextMocked;
    private SmbGatewaySharedFSLifeCycle lifeCycle;
    private FileServerStore servers;
    private HistoryStore history;
    private FileSharesAccess access;
    private FileServerAgent agent;
    private ServiceOfferingDao serviceOfferingDao;

    @Before
    public void setUp() {
        callContextMocked = mockStatic(CallContext.class);
        CallContext ctx = mock(CallContext.class);
        when(ctx.getCallingUserId()).thenReturn(10L);
        callContextMocked.when(CallContext::current).thenReturn(ctx);

        lifeCycle = new SmbGatewaySharedFSLifeCycle();
        servers = mock(FileServerStore.class);
        history = mock(HistoryStore.class);
        access = mock(FileSharesAccess.class);
        agent = mock(FileServerAgent.class);
        serviceOfferingDao = mock(ServiceOfferingDao.class);
        ReflectionTestUtils.setField(lifeCycle, "servers", servers);
        ReflectionTestUtils.setField(lifeCycle, "history", history);
        ReflectionTestUtils.setField(lifeCycle, "access", access);
        ReflectionTestUtils.setField(lifeCycle, "agent", agent);
        ReflectionTestUtils.setField(lifeCycle, "smbServiceOfferingDao", serviceOfferingDao);
    }

    @After
    public void tearDown() {
        callContextMocked.close();
    }

    @Test
    public void theProviderDescribesAnSmbGatewayThatTheGenericCommandCannotCreate() {
        SmbGatewaySharedFSProvider provider = new SmbGatewaySharedFSProvider();
        ReflectionTestUtils.setField(provider, "lifecycle", lifeCycle);
        assertEquals("SMBGATEWAY", provider.getName());
        assertEquals(SharedFS.Protocol.SMB, provider.getProtocol());
        assertEquals(EnumSet.of(SharedFS.FileSystemType.BTRFS, SharedFS.FileSystemType.NTFS), provider.getSupportedFileSystemTypes());
        assertFalse(provider.isGenericCreateAllowed());
        assertEquals(lifeCycle, provider.getSharedFSLifeCycle());
        assertEquals(SharedFSProvider.SharedFSProviderType.SMBGATEWAY.toString(), SmbGatewaySharedFSProvider.NAME);
    }

    @Test
    public void theHookDelegatesToTheRoleTableAndPropagatesARefusal() {
        SharedFS fs = mock(SharedFS.class);
        Account caller = mock(Account.class);
        lifeCycle.authorizeOperation(fs, Operation.STOP, caller);
        verify(access).authorize(fs, Operation.STOP, caller);
        doThrow(new PermissionDeniedException("no")).when(access).authorize(fs, Operation.EXPUNGE, caller);
        assertThrows(PermissionDeniedException.class, () -> lifeCycle.authorizeOperation(fs, Operation.EXPUNGE, caller));
    }

    @Test
    public void onExpungeMarksTheRowRemovedAndWritesHistory() {
        SharedFS fs = mock(SharedFS.class);
        when(fs.getId()).thenReturn(42L);
        FileServer s = new FileServer();
        s.id = 5;
        when(servers.findBySharedFs(42L)).thenReturn(s);
        lifeCycle.onExpunge(fs);
        verify(history).record(5L, null, "SERVER.EXPUNGE", "File server expunged", 10L);
        verify(servers).markRemoved(42L);
    }

    @Test
    public void onExpungeOfAShareWithoutSmbDetailDoesNothing() {
        SharedFS fs = mock(SharedFS.class);
        when(fs.getId()).thenReturn(43L);
        lifeCycle.onExpunge(fs);
        verify(servers, never()).markRemoved(43L);
    }

    @Test
    public void theServiceOfferingMustBeOnTheAllowListAndHa() {
        DataCenter zone = mock(DataCenter.class);
        when(zone.getId()).thenReturn(1L);
        assertThrows(InvalidParameterValueException.class, () -> lifeCycle.checkPrerequisites(zone, 9L));   // unknown offering
        ServiceOfferingVO so = mock(ServiceOfferingVO.class);
        when(so.getId()).thenReturn(9L);
        when(so.getUuid()).thenReturn("so-9");
        when(so.isOfferHA()).thenReturn(true);
        when(serviceOfferingDao.findById(9L)).thenReturn(so);
        InvalidParameterValueException e = assertThrows(InvalidParameterValueException.class, () -> lifeCycle.checkPrerequisites(zone, 9L));
        assertTrue(e.getMessage(), e.getMessage().contains("not allowed"));   // the allow list is empty by default
    }

    @Test
    public void deployingWithoutSmbDetailOrWithoutAFlavourFailsBeforeAnyVmIsCreated() throws Exception {
        SharedFS fs = mock(SharedFS.class);
        when(fs.getId()).thenReturn(42L);
        CloudRuntimeException e = assertThrows(CloudRuntimeException.class, () -> lifeCycle.deploySharedFS(fs, 1L, 2L, 10L, null, null));
        assertTrue(e.getMessage(), e.getMessage().contains("createFileServer"));

        FileServer s = new FileServer();
        s.flavor = "windows";
        when(servers.findBySharedFs(42L)).thenReturn(s);
        when(agent.requireFlavor(any())).thenThrow(new CloudRuntimeException("flavour windows is not available"));
        assertThrows(CloudRuntimeException.class, () -> lifeCycle.deploySharedFS(fs, 1L, 2L, 10L, null, null));
        verify(history, never()).record(org.mockito.ArgumentMatchers.anyLong(), any(), org.mockito.ArgumentMatchers.eq("SERVER.DEPLOY"), any(), any());
    }

    @Test
    public void anAllocatedDataDiskIsAttachedThroughTheStockPathBeforeTheBootstrap() {
        com.cloud.storage.dao.VolumeDao volumeDao = mock(com.cloud.storage.dao.VolumeDao.class);
        com.cloud.storage.VolumeApiService volumeApi = mock(com.cloud.storage.VolumeApiService.class);
        ReflectionTestUtils.setField(lifeCycle, "smbVolumeDao", volumeDao);
        ReflectionTestUtils.setField(lifeCycle, "smbVolumeApiService", volumeApi);
        com.cloud.storage.VolumeVO allocated = mock(com.cloud.storage.VolumeVO.class);
        when(allocated.getId()).thenReturn(7L);
        when(allocated.getState()).thenReturn(com.cloud.storage.Volume.State.Allocated);
        com.cloud.storage.VolumeVO ready = mock(com.cloud.storage.VolumeVO.class);
        when(ready.getState()).thenReturn(com.cloud.storage.Volume.State.Ready);
        when(ready.getInstanceId()).thenReturn(31L);
        when(volumeDao.findById(7L)).thenReturn(ready);
        assertEquals(ready, lifeCycle.attachDataDiskIfAllocated(31L, allocated));
        verify(allocated).setInstanceId(null);
        verify(volumeDao).update(7L, allocated);
        verify(volumeApi).attachVolumeToVM(31L, 7L, null, true, false);
    }

    @Test
    public void theGatewayGoesIntoTheDedicatedProxmoxPoolAndAFailureStopsTheDeployment() {
        org.apache.cloudstack.framework.extensions.manager.ExtensionsManager ext = mock(org.apache.cloudstack.framework.extensions.manager.ExtensionsManager.class);
        ReflectionTestUtils.setField(lifeCycle, "smbExtensionsManager", ext);
        com.cloud.uservm.UserVm vm = mock(com.cloud.uservm.UserVm.class);
        assertEquals("fileservers", FileSharesConfig.GatewayPool.defaultValue());
        when(ext.setInstancePool(vm, "fileservers", false)).thenReturn(new com.cloud.agent.api.Answer(null, true, "ok"));
        lifeCycle.placeInGatewayPool(vm, 1L, 5L, 10L);
        verify(ext).setInstancePool(vm, "fileservers", false);
        verify(history).record(5L, null, "SERVER.POOL", "Gateway VM placed in the Proxmox pool fileservers", 10L);

        when(ext.setInstancePool(vm, "fileservers", false)).thenReturn(new com.cloud.agent.api.Answer(null, false, "pool does not exist"));
        CloudRuntimeException e = assertThrows(CloudRuntimeException.class, () -> lifeCycle.placeInGatewayPool(vm, 1L, 5L, 10L));
        assertTrue(e.getMessage().contains("pool does not exist"));
    }

    @Test
    public void aFailureAfterTheGatewayIsDeployedRemovesTheGateway() throws Exception {
        SmbGatewaySharedFSLifeCycle lc = org.mockito.Mockito.spy(lifeCycle);
        SharedFS fs = mock(SharedFS.class);
        when(fs.getId()).thenReturn(42L);
        when(fs.getDataCenterId()).thenReturn(1L);
        FileServer s = new FileServer();
        s.id = 5;
        s.flavor = "samba";
        when(servers.findBySharedFs(42L)).thenReturn(s);
        ReflectionTestUtils.setField(lc, "smbAccountMgr", mock(com.cloud.user.AccountManager.class));
        org.mockito.Mockito.doReturn(mock(com.cloud.storage.VMTemplateVO.class)).when(lc).templateOf("samba", 1L);
        com.cloud.uservm.UserVm vm = mock(com.cloud.uservm.UserVm.class);
        when(vm.getId()).thenReturn(31L);
        org.mockito.Mockito.doReturn(vm).when(lc).deployGatewayVm(any(), any(), any(), any(), any(), any(), any(), any(), any());
        org.mockito.Mockito.doThrow(new CloudRuntimeException("No host found for the instance")).when(lc).placeInGatewayPool(vm, 1L, 5L, 10L);
        org.mockito.Mockito.doNothing().when(lc).expungeGateway(31L);
        assertThrows(CloudRuntimeException.class, () -> lc.deploySharedFS(fs, 1L, 2L, 10L, null, null));
        verify(lc).expungeGateway(31L);
    }

    @Test
    public void aReadyDataDiskIsLeftAloneAndAFailedAttachStopsTheDeployment() {
        com.cloud.storage.dao.VolumeDao volumeDao = mock(com.cloud.storage.dao.VolumeDao.class);
        com.cloud.storage.VolumeApiService volumeApi = mock(com.cloud.storage.VolumeApiService.class);
        ReflectionTestUtils.setField(lifeCycle, "smbVolumeDao", volumeDao);
        ReflectionTestUtils.setField(lifeCycle, "smbVolumeApiService", volumeApi);
        com.cloud.storage.VolumeVO ready = mock(com.cloud.storage.VolumeVO.class);
        when(ready.getState()).thenReturn(com.cloud.storage.Volume.State.Ready);
        assertEquals(ready, lifeCycle.attachDataDiskIfAllocated(31L, ready));
        verify(volumeApi, never()).attachVolumeToVM(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());

        com.cloud.storage.VolumeVO allocated = mock(com.cloud.storage.VolumeVO.class);
        when(allocated.getId()).thenReturn(8L);
        when(allocated.getState()).thenReturn(com.cloud.storage.Volume.State.Allocated);
        when(volumeDao.findById(8L)).thenReturn(allocated);
        assertThrows(CloudRuntimeException.class, () -> lifeCycle.attachDataDiskIfAllocated(31L, allocated));
    }
}
