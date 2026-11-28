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
package org.apache.cloudstack.framework.extensions.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.apache.cloudstack.extension.ExtensionHelper;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.network.IpAddress;
import com.cloud.network.Network.Service;
import com.cloud.network.NetworkModel;
import com.cloud.network.Site2SiteVpnConnection;
import com.cloud.network.dao.Site2SiteCustomerGatewayDao;
import com.cloud.network.dao.Site2SiteCustomerGatewayVO;
import com.cloud.network.dao.Site2SiteVpnGatewayDao;
import com.cloud.network.dao.Site2SiteVpnGatewayVO;
import com.cloud.network.vpc.VpcOfferingServiceMapVO;
import com.cloud.network.vpc.VpcVO;
import com.cloud.network.vpc.dao.VpcDao;
import com.cloud.network.vpc.dao.VpcOfferingServiceMapDao;
import com.cloud.dc.VlanVO;
import com.cloud.dc.dao.VlanDao;
import com.cloud.utils.net.Ip;
import com.google.gson.JsonObject;

public class NetworkExtensionElementVpnTest {

    private NetworkExtensionElement element;
    private VpcOfferingServiceMapDao offeringMap;
    private ExtensionHelper extensionHelper;
    private Site2SiteVpnGatewayDao gateways;
    private Site2SiteCustomerGatewayDao peers;
    private VpcVO vpc;
    private Site2SiteVpnConnection conn;

    @Before
    public void setUp() {
        element = spy(new NetworkExtensionElement());
        offeringMap = mock(VpcOfferingServiceMapDao.class);
        extensionHelper = mock(ExtensionHelper.class);
        gateways = mock(Site2SiteVpnGatewayDao.class);
        peers = mock(Site2SiteCustomerGatewayDao.class);
        VpcDao vpcs = mock(VpcDao.class);
        NetworkModel networkModel = mock(NetworkModel.class);
        VlanDao vlans = mock(VlanDao.class);
        ReflectionTestUtils.setField(element, "vpcOfferingServiceMapDao", offeringMap);
        ReflectionTestUtils.setField(element, "extensionHelper", extensionHelper);
        ReflectionTestUtils.setField(element, "s2sVpnGatewayDao", gateways);
        ReflectionTestUtils.setField(element, "s2sCustomerGatewayDao", peers);
        ReflectionTestUtils.setField(element, "vpcDao", vpcs);
        ReflectionTestUtils.setField(element, "networkModel", networkModel);
        ReflectionTestUtils.setField(element, "vlanDao", vlans);

        vpc = mock(VpcVO.class);
        when(vpc.getId()).thenReturn(7L);
        when(vpc.getZoneId()).thenReturn(1L);
        when(vpc.getVpcOfferingId()).thenReturn(70L);
        when(vpc.getCidr()).thenReturn("10.7.0.0/16");
        when(vpcs.findById(7L)).thenReturn(vpc);

        Site2SiteVpnGatewayVO gateway = mock(Site2SiteVpnGatewayVO.class);
        when(gateway.getVpcId()).thenReturn(7L);
        when(gateway.getAddrId()).thenReturn(234L);
        when(gateways.findById(5L)).thenReturn(gateway);
        IpAddress ip = mock(IpAddress.class);
        when(ip.getAddress()).thenReturn(new Ip("103.153.30.234"));
        when(ip.getVlanId()).thenReturn(300L);
        when(networkModel.getIp(234L)).thenReturn(ip);
        VlanVO vlan = mock(VlanVO.class);
        when(vlan.getVlanTag()).thenReturn("vlan://300");
        when(vlan.getVlanGateway()).thenReturn("103.153.30.129");
        when(vlan.getVlanNetmask()).thenReturn("255.255.255.128");
        when(vlans.findById(300L)).thenReturn(vlan);

        Site2SiteCustomerGatewayVO peer = mock(Site2SiteCustomerGatewayVO.class);
        when(peer.getUuid()).thenReturn("cgw-uuid");
        when(peer.getName()).thenReturn("office");
        when(peer.getGatewayIp()).thenReturn("198.51.100.9");
        when(peer.getGuestCidrList()).thenReturn("192.168.50.0/24,192.168.51.0/24");
        when(peer.getIkeVersion()).thenReturn("ike2");
        when(peer.getIkePolicy()).thenReturn("aes256-sha256;modp2048");
        when(peer.getEspPolicy()).thenReturn("aes256-sha256");
        when(peer.getIkeLifetime()).thenReturn(86400L);
        when(peer.getEspLifetime()).thenReturn(3600L);
        when(peer.getDpd()).thenReturn(true);
        when(peer.getIpsecPsk()).thenReturn("correct-horse-battery");
        when(peers.findById(9L)).thenReturn(peer);

        conn = mock(Site2SiteVpnConnection.class);
        when(conn.getUuid()).thenReturn("conn-uuid");
        when(conn.getVpnGatewayId()).thenReturn(5L);
        when(conn.getCustomerGatewayId()).thenReturn(9L);
        when(conn.isPassive()).thenReturn(false);
    }

    private void vpnProvider(String provider, boolean isExtension) {
        VpcOfferingServiceMapVO map = mock(VpcOfferingServiceMapVO.class);
        when(map.getProvider()).thenReturn(provider);
        when(offeringMap.listProvidersForServiceForVpcOffering(70L, Service.Vpn)).thenReturn(List.of(map));
        when(extensionHelper.isNetworkExtensionProvider(provider)).thenReturn(isExtension);
    }

    @Test
    public void aVpcWhoseVpnIsTheVirtualRouterIsLeftAlone() throws Exception {
        vpnProvider("VpcVirtualRouter", false);
        assertTrue(element.startSite2SiteVpn(conn));
        assertTrue(element.stopSite2SiteVpn(conn));
        verify(element, never()).executeVpcScript(any(), anyString(), any());
    }

    @Test
    public void anExtensionVpcGetsTheConnectionThroughItsProvider() throws Exception {
        vpnProvider("p1-ucg", true);
        NetworkExtensionElement scoped = spy(element.withProviderName("p1-ucg"));  // carries the injected DAOs, as in production
        doReturn(scoped).when(element).withProviderName("p1-ucg");
        doReturn(true).when(scoped).executeVpcScript(eq(vpc), anyString(), any());
        assertTrue(element.startSite2SiteVpn(conn));

        ArgumentCaptor<JsonObject> payload = ArgumentCaptor.forClass(JsonObject.class);
        verify(scoped).executeVpcScript(eq(vpc), eq(NetworkExtensionElement.CMD_START_SITE2SITE_VPN), payload.capture());
        JsonObject p = payload.getValue();
        assertEquals("7", p.get("vpc_id").getAsString());
        assertEquals("103.153.30.234", p.get("public_ip").getAsString());
        assertEquals("198.51.100.9", p.get("peer_address").getAsString());
        assertEquals("192.168.50.0/24,192.168.51.0/24", p.get("peer_cidrs").getAsString());
        assertEquals("aes256-sha256;modp2048", p.get("ike_policy").getAsString());
        assertEquals("correct-horse-battery", p.get("psk").getAsString());
        assertEquals("conn-uuid", p.get("vpn_connection_id").getAsString());

        doReturn(false).when(scoped).executeVpcScript(eq(vpc), eq(NetworkExtensionElement.CMD_STOP_SITE2SITE_VPN), any());
        assertFalse(element.stopSite2SiteVpn(conn));
    }

    @Test
    public void aMissingCustomerGatewayFailsWithoutCallingTheScript() throws Exception {
        vpnProvider("p1-ucg", true);
        when(peers.findById(9L)).thenReturn(null);
        NetworkExtensionElement scoped = spy(element.withProviderName("p1-ucg"));
        doReturn(scoped).when(element).withProviderName("p1-ucg");
        assertFalse(element.startSite2SiteVpn(conn));
        verify(scoped, never()).executeVpcScript(any(), anyString(), any());
    }
}
