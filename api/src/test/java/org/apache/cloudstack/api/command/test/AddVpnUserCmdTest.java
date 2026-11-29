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
package org.apache.cloudstack.api.command.test;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.command.user.vpn.AddVpnUserCmd;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.network.VpnUser;
import com.cloud.network.vpn.RemoteAccessVpnService;
import com.cloud.user.Account;
import com.cloud.user.AccountService;

public class AddVpnUserCmdTest {
    private final AddVpnUserCmd cmd = new AddVpnUserCmd();
    private final RemoteAccessVpnService service = Mockito.mock(RemoteAccessVpnService.class);

    @Before
    public void setUp() {
        cmd._accountService = Mockito.mock(AccountService.class);
        Account owner = Mockito.mock(Account.class);
        Mockito.when(cmd._accountService.finalizeAccountId(null, null, null, true)).thenReturn(2L);
        Mockito.when(cmd._accountService.getAccount(2L)).thenReturn(owner);
        Mockito.when(owner.getId()).thenReturn(2L);
        cmd._ravService = service;
        ReflectionTestUtils.setField(cmd, "userName", "vpn-user");
    }

    private void assertCreated(String password, String publicKey) {
        ReflectionTestUtils.setField(cmd, "password", password);
        ReflectionTestUtils.setField(cmd, "publicKey", publicKey);
        VpnUser result = Mockito.mock(VpnUser.class);
        Mockito.when(result.getId()).thenReturn(7L);
        Mockito.when(result.getUuid()).thenReturn("vpn-user-uuid");
        Mockito.when(service.addVpnUser(2L, "vpn-user", password, publicKey)).thenReturn(result);
        cmd.create();
        Mockito.verify(service).addVpnUser(2L, "vpn-user", password, publicKey);
        Assert.assertEquals(Long.valueOf(7L), cmd.getEntityId());
        Assert.assertEquals("vpn-user-uuid", cmd.getEntityUuid());
    }

    @Test
    public void testCreateSuccess() {
        assertCreated("test-password", null);
    }

    @Test
    public void testCreateWithWireGuardPublicKey() {
        assertCreated(null, "test-public-key");
    }

    @Test
    public void testCreateFailure() {
        ReflectionTestUtils.setField(cmd, "password", "test-password");
        ServerApiException error = Assert.assertThrows(ServerApiException.class, cmd::create);
        Assert.assertEquals("Failed to add VPN User", error.getDescription());
        Mockito.verify(service).addVpnUser(2L, "vpn-user", "test-password", null);
    }
}
