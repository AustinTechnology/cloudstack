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
package com.cloud.network.vpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Base64;
import java.util.List;

import org.junit.Test;

import com.cloud.exception.InvalidParameterValueException;
import com.cloud.network.Network.Provider;
import com.cloud.network.Network.Service;
import com.cloud.network.VpnUserVO;
import com.cloud.network.dao.RemoteAccessVpnVO;
import com.cloud.network.element.NetworkElement;
import com.cloud.network.element.RemoteAccessVPNServiceProvider;
import com.cloud.network.vpc.VpcOfferingServiceMapVO;
import com.cloud.network.vpc.VpcVO;
import com.cloud.network.vpc.dao.VpcDao;
import com.cloud.network.vpc.dao.VpcOfferingServiceMapDao;

public class RemoteAccessVpnWireGuardTest {

    interface VpnElement extends NetworkElement, RemoteAccessVPNServiceProvider {
    }

    private static VpnElement element(String provider) {
        VpnElement e = mock(VpnElement.class);
        when(e.getProvider()).thenReturn(Provider.createTransientProvider(provider));
        return e;
    }

    private static VpnUserVO user(Integer index) {
        VpnUserVO u = new VpnUserVO(2L, 1L, "u" + index, "pw123");
        u.setTunnelIndex(index);
        return u;
    }

    @Test
    public void anExtensionVpcSkipsTheVirtualRouter() {
        RemoteAccessVpnManagerImpl manager = new RemoteAccessVpnManagerImpl();
        VpcDao vpcs = mock(VpcDao.class);
        VpcOfferingServiceMapDao offeringMap = mock(VpcOfferingServiceMapDao.class);
        manager._vpcDao = vpcs;
        manager.vpcOfferingServiceMapDao = offeringMap;
        VpnElement router = element("VpcVirtualRouter");
        VpnElement extension = element(Provider.NetworkExtension.getName());
        manager.setVpnServiceProviders(List.of(router, extension));

        VpcVO vpc = mock(VpcVO.class);
        when(vpc.getVpcOfferingId()).thenReturn(70L);
        when(vpcs.findById(7L)).thenReturn(vpc);
        VpcOfferingServiceMapVO map = mock(VpcOfferingServiceMapVO.class);
        when(map.getProvider()).thenReturn("p1-ucg");
        when(offeringMap.listProvidersForServiceForVpcOffering(70L, Service.Vpn)).thenReturn(List.of(map));

        RemoteAccessVpnVO vpcVpn = new RemoteAccessVpnVO(2L, 1L, null, 234L, 7L, "10.1.2.1", "10.1.2.2-10.1.2.8", "psk");
        assertEquals(List.of(extension), manager.providersFor(vpcVpn));

        when(map.getProvider()).thenReturn("VpcVirtualRouter");
        assertEquals(List.of(router, extension), manager.providersFor(vpcVpn));

        RemoteAccessVpnVO networkVpn = new RemoteAccessVpnVO(2L, 1L, 5L, 234L, null, "10.1.2.1", "10.1.2.2-10.1.2.8", "psk");
        assertEquals(List.of(router, extension), manager.providersFor(networkVpn));
    }

    interface S2sElement extends NetworkElement, com.cloud.network.element.Site2SiteVpnServiceProvider {
    }

    @Test
    public void siteToSiteGoesOnlyToTheVpcsProvider() {
        Site2SiteVpnManagerImpl manager = new Site2SiteVpnManagerImpl();
        VpcDao vpcs = mock(VpcDao.class);
        VpcOfferingServiceMapDao offeringMap = mock(VpcOfferingServiceMapDao.class);
        manager._vpcDao = vpcs;
        manager.vpcOfferingServiceMapDao = offeringMap;
        S2sElement router = mock(S2sElement.class);
        when(router.getProvider()).thenReturn(Provider.createTransientProvider("VpcVirtualRouter"));
        S2sElement extension = mock(S2sElement.class);
        when(extension.getProvider()).thenReturn(Provider.createTransientProvider(Provider.NetworkExtension.getName()));
        manager.setS2sProviders(List.of(router, extension));
        VpcVO vpc = mock(VpcVO.class);
        when(vpc.getVpcOfferingId()).thenReturn(70L);
        when(vpcs.findById(7L)).thenReturn(vpc);
        VpcOfferingServiceMapVO map = mock(VpcOfferingServiceMapVO.class);
        when(map.getProvider()).thenReturn("p1-ucg");
        when(offeringMap.listProvidersForServiceForVpcOffering(70L, Service.Vpn)).thenReturn(List.of(map));
        com.cloud.network.Site2SiteVpnGateway gateway = mock(com.cloud.network.Site2SiteVpnGateway.class);
        when(gateway.getVpcId()).thenReturn(7L);
        assertEquals(List.of(extension), manager.providersFor(gateway));
        when(map.getProvider()).thenReturn("VpcVirtualRouter");
        assertEquals(List.of(router, extension), manager.providersFor(gateway));
    }

    @Test
    public void tunnelSlotsAndAddresses() {
        RemoteAccessVpnManagerImpl manager = new RemoteAccessVpnManagerImpl();
        assertEquals(0, manager.firstFreeTunnelIndex(List.of(user(null))));
        assertEquals(1, manager.firstFreeTunnelIndex(List.of(user(0), user(2))));

        RemoteAccessVpnVO vpn = new RemoteAccessVpnVO(2L, 1L, null, 234L, 7L, "10.1.2.1", "10.1.2.2-10.1.2.8", "psk");
        assertEquals("10.1.2.2", RemoteAccessVpnService.wireGuardClientAddress(vpn, user(0)));
        assertEquals("10.1.2.8", RemoteAccessVpnService.wireGuardClientAddress(vpn, user(6)));
        assertNull(RemoteAccessVpnService.wireGuardClientAddress(vpn, user(7)));  // past the end of the range
        assertNull(RemoteAccessVpnService.wireGuardClientAddress(vpn, user(null)));
    }

    @Test
    public void onlyRealWireGuardKeysAreAccepted() {
        RemoteAccessVpnManagerImpl manager = new RemoteAccessVpnManagerImpl();
        manager.validateWireGuardPublicKey(Base64.getEncoder().encodeToString(new byte[32]));
        for (String bad : new String[] {"not base64!", Base64.getEncoder().encodeToString(new byte[31])}) {
            try {
                manager.validateWireGuardPublicKey(bad);
                throw new AssertionError("accepted " + bad);
            } catch (InvalidParameterValueException expected) {
                // ok
            }
        }
    }
}
