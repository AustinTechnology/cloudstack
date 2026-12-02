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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.CreateFileServerCmd;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.network.Network;
import com.cloud.network.dao.NetworkDao;
import com.cloud.network.dao.NetworkVO;
import com.cloud.service.ServiceOfferingVO;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.DiskOfferingVO;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

public class FileServerServiceImplTest {
    private static final long OWNER = 3L;
    private static final long ZONE = 4L;
    private static final long NETWORK = 5L;

    private MockedStatic<CallContext> callContextMocked;
    private FileServerServiceImpl service;
    private AccountManager accountMgr;
    private DataCenterDao dataCenterDao;
    private NetworkDao networkDao;
    private ServiceOfferingDao serviceOfferingDao;
    private DiskOfferingDao diskOfferingDao;
    private FileServerStore servers;
    private HistoryStore history;
    private FileSharesAccess access;
    private FileServerAgent agent;
    private FileServerFlavor samba;
    private NetworkVO network;
    private ServiceOfferingVO serviceOffering;
    private CreateFileServerCmd cmd;

    @Before
    public void setUp() {
        callContextMocked = mockStatic(CallContext.class);
        CallContext ctx = mock(CallContext.class);
        Account caller = mock(Account.class);
        when(caller.getId()).thenReturn(9L);
        when(ctx.getCallingAccount()).thenReturn(caller);
        when(ctx.getCallingUserId()).thenReturn(10L);
        callContextMocked.when(CallContext::current).thenReturn(ctx);

        service = spy(new FileServerServiceImpl());
        accountMgr = mock(AccountManager.class);
        dataCenterDao = mock(DataCenterDao.class);
        networkDao = mock(NetworkDao.class);
        serviceOfferingDao = mock(ServiceOfferingDao.class);
        diskOfferingDao = mock(DiskOfferingDao.class);
        servers = mock(FileServerStore.class);
        history = mock(HistoryStore.class);
        access = mock(FileSharesAccess.class);
        agent = mock(FileServerAgent.class);
        for (Object[] f : new Object[][] {{"accountMgr", accountMgr}, {"dataCenterDao", dataCenterDao}, {"networkDao", networkDao}, {"serviceOfferingDao", serviceOfferingDao},
                {"diskOfferingDao", diskOfferingDao}, {"servers", servers}, {"history", history}, {"access", access}, {"agent", agent}}) {
            ReflectionTestUtils.setField(service, (String) f[0], f[1]);
        }

        Account owner = mock(Account.class);
        when(owner.getId()).thenReturn(OWNER);
        when(owner.getDomainId()).thenReturn(7L);
        when(accountMgr.getActiveAccountById(OWNER)).thenReturn(owner);
        DataCenterVO zone = mock(DataCenterVO.class);
        when(zone.getId()).thenReturn(ZONE);
        when(dataCenterDao.findById(ZONE)).thenReturn(zone);

        samba = mock(FileServerFlavor.class);
        when(samba.name()).thenReturn("samba");
        when(samba.fsType()).thenReturn(SharedFS.FileSystemType.BTRFS);
        when(samba.minCpu()).thenReturn(2);
        when(samba.minRamMb()).thenReturn(2048L);
        when(agent.flavor("samba")).thenReturn(samba);
        when(agent.channelAvailable()).thenReturn(true);
        when(agent.flavorNames()).thenReturn(List.of("samba"));

        serviceOffering = mock(ServiceOfferingVO.class);
        when(serviceOffering.getId()).thenReturn(11L);
        when(serviceOffering.getUuid()).thenReturn("so-11");
        when(serviceOffering.isOfferHA()).thenReturn(true);
        when(serviceOffering.getCpu()).thenReturn(2);
        when(serviceOffering.getRamSize()).thenReturn(2048);
        when(serviceOfferingDao.findById(11L)).thenReturn(serviceOffering);
        DiskOfferingVO diskOffering = mock(DiskOfferingVO.class);
        when(diskOffering.getId()).thenReturn(12L);
        when(diskOffering.getUuid()).thenReturn("do-12");
        when(diskOfferingDao.findById(12L)).thenReturn(diskOffering);
        network = mock(NetworkVO.class);
        when(network.getGuestType()).thenReturn(Network.GuestType.Isolated);
        when(network.getCidr()).thenReturn("10.1.2.0/24");
        when(networkDao.findById(NETWORK)).thenReturn(network);

        // settings: a template for samba, the offerings on the allow lists
        doAnswer(i -> {
            ConfigKey<String> k = i.getArgument(0);
            if (k == FileSharesConfig.SambaTemplate) {
                return "tpl-1";
            }
            if (k == FileSharesConfig.ServiceOfferings) {
                return "so-11";
            }
            if (k == FileSharesConfig.DiskOfferings) {
                return "do-12";
            }
            return "";
        }).when(service).setting(any(), anyLong());

        cmd = mock(CreateFileServerCmd.class);
        when(cmd.getEntityOwnerId()).thenReturn(OWNER);
        when(cmd.getFlavor()).thenReturn("samba");
        when(cmd.getZoneId()).thenReturn(ZONE);
        when(cmd.getFsFormat()).thenReturn("btrfs");
        when(cmd.getServiceOfferingId()).thenReturn(11L);
        when(cmd.getDiskOfferingId()).thenReturn(12L);
        when(cmd.getNetworkId()).thenReturn(NETWORK);
        when(cmd.getHostname()).thenReturn("FS-ACME01");
        when(cmd.getDnsServers()).thenReturn("10.1.2.10, 10.1.2.11");
        when(cmd.getAllowedCidrs()).thenReturn(null);
        when(cmd.getName()).thenReturn("acme-files");
    }

    @After
    public void tearDown() {
        callContextMocked.close();
    }

    private void assertRefused(String contains) {
        ServerApiException e = assertThrows(ServerApiException.class, () -> service.validateCreate(cmd));
        assertTrue(e.getDescription(), e.getDescription().contains(contains));
    }

    @Test
    public void aValidRequestPasses() {
        service.validateCreate(cmd);
        verify(access).requireManage(any(Account.class), eq(7L));
    }

    @Test
    public void aDomainThatIsNotEnabledIsRefusedBeforeAnythingElse() {
        doThrow(new PermissionDeniedException(FileSharesAccess.DISABLED)).when(access).requireManage(any(Account.class), eq(7L));
        assertThrows(PermissionDeniedException.class, () -> service.validateCreate(cmd));
        verify(agent, never()).flavor(any());
    }

    @Test
    public void aFlavourWithoutABeanIsRefused() {
        when(cmd.getFlavor()).thenReturn("windows");
        assertRefused("flavour windows is not available");
    }

    @Test
    public void aFlavourWithoutATemplateIsRefused() {
        doReturn("").when(service).setting(eq(FileSharesConfig.SambaTemplate), anyLong());
        assertRefused("No template is set");
    }

    @Test
    public void aMissingGuestAgentChannelIsRefused() {
        when(agent.channelAvailable()).thenReturn(false);
        assertRefused("guest agent channel");
    }

    @Test
    public void theFilesystemMustBeTheFlavoursOwn() {
        when(cmd.getFsFormat()).thenReturn("xfs");
        assertRefused("btrfs");
    }

    @Test
    public void anOfferingThatIsNotOnTheAllowListIsRefused() {
        doReturn("").when(service).setting(eq(FileSharesConfig.ServiceOfferings), anyLong());
        assertRefused("service offering is not allowed");
        doReturn("so-11").when(service).setting(eq(FileSharesConfig.ServiceOfferings), anyLong());
        doReturn("").when(service).setting(eq(FileSharesConfig.DiskOfferings), anyLong());
        assertRefused("disk offering is not allowed");
    }

    @Test
    public void aGatewayBelowTheFlavoursMinimumIsRefused() {
        when(samba.minRamMb()).thenReturn(4096L);
        assertRefused("at least 2 vCPU and 4096 MB");
    }

    @Test
    public void aSharedNetworkIsRefusedAndAnL2NetworkNeedsItsAddress() {
        when(network.getGuestType()).thenReturn(Network.GuestType.Shared);
        assertRefused("VPC tier");
        when(network.getGuestType()).thenReturn(Network.GuestType.L2);
        assertRefused("address, netmask and gateway");
        when(cmd.getIpAddress()).thenReturn("10.9.0.5");
        when(cmd.getNetmask()).thenReturn("255.255.255.0");
        when(cmd.getGateway()).thenReturn("10.9.0.1");
        service.validateCreate(cmd);
    }

    @Test
    public void hostnamesMustBeNetbiosNamesUniqueInTheAccount() {
        for (String bad : new String[] {null, "", "1234", "-fs", "fs-", "fs_01", "averyveryverylongname", "fs 01"}) {
            when(cmd.getHostname()).thenReturn(bad);
            assertRefused("NetBIOS");
        }
        for (String good : new String[] {"FS01", "a", "fs-acme-01", "ACME1234567890", "FILESERVER-0001".substring(0, 15)}) {
            assertTrue(good, FileServerServiceImpl.NETBIOS.matcher(good).matches());
        }
        when(cmd.getHostname()).thenReturn("FS01");
        when(servers.hostnameInUse(OWNER, "FS01")).thenReturn(true);
        assertRefused("already has a file server");
    }

    @Test
    public void dnsServersAndCidrsAreValidated() {
        when(cmd.getDnsServers()).thenReturn("");
        assertRefused("1 to 4 DNS servers");
        when(cmd.getDnsServers()).thenReturn("10.0.0.1,10.0.0.2,10.0.0.3,10.0.0.4,10.0.0.5");
        assertRefused("1 to 4 DNS servers");
        when(cmd.getDnsServers()).thenReturn("not-an-ip");
        assertRefused("Not an IP address");
        when(cmd.getDnsServers()).thenReturn("10.0.0.1");
        when(cmd.getAllowedCidrs()).thenReturn("10.0.0.0/33");
        assertRefused("Not a CIDR");
        when(cmd.getAllowedCidrs()).thenReturn("10.0.0.0/24,192.168.1.0/24");
        service.validateCreate(cmd);
    }

    @Test
    public void recordServerStoresDhcpDefaultsAndTheNetworkCidr() {
        service.recordServer(42L, cmd);
        ArgumentCaptor<FileServer> captor = ArgumentCaptor.forClass(FileServer.class);
        verify(servers).insert(captor.capture());
        FileServer s = captor.getValue();
        assertEquals(42L, s.sharedFsId);
        assertEquals("samba", s.flavor);
        assertEquals("FS-ACME01", s.hostname);
        assertEquals("dhcp", s.ipMode);
        assertFalse(s.isStatic());
        assertEquals("10.1.2.10,10.1.2.11", s.dnsServers);
        assertEquals("10.1.2.0/24", s.allowedCidrs);
        verify(history).record(anyLong(), eq(null), eq("SERVER.CREATE"), any(), eq(10L));
    }

    @Test
    public void recordServerOnL2StoresTheStaticAddressAndDerivesTheCidr() {
        when(network.getGuestType()).thenReturn(Network.GuestType.L2);
        when(cmd.getIpAddress()).thenReturn("10.9.0.5");
        when(cmd.getNetmask()).thenReturn("255.255.255.0");
        when(cmd.getGateway()).thenReturn("10.9.0.1");
        service.recordServer(43L, cmd);
        ArgumentCaptor<FileServer> captor = ArgumentCaptor.forClass(FileServer.class);
        verify(servers).insert(captor.capture());
        FileServer s = captor.getValue();
        assertTrue(s.isStatic());
        assertEquals("10.9.0.5", s.staticIp);
        assertEquals("10.9.0.0/24", s.allowedCidrs);
    }
}
