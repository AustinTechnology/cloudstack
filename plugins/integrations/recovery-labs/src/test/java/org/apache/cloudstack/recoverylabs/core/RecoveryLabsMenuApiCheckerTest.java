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
package org.apache.cloudstack.recoverylabs.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

import java.util.List;

import org.apache.cloudstack.acl.Role;
import org.apache.cloudstack.acl.RoleType;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;

import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;

@RunWith(MockitoJUnitRunner.Silent.class)
public class RecoveryLabsMenuApiCheckerTest {
    @Mock
    private AccountManager accountManager;
    @Spy
    @InjectMocks
    private RecoveryLabsMenuApiChecker checker;

    private final List<String> apis = List.of("listVolumes", "listRecoveryLabRuns", "listRecoveryLabJobs", "downloadRecoveryLabReport", "listFileServers");
    private final User user = Mockito.mock(User.class);

    private Role role(RoleType type) {
        Role r = Mockito.mock(Role.class);
        Mockito.when(r.getRoleType()).thenReturn(type);
        return r;
    }

    @Before
    public void setUp() {
        Account account = Mockito.mock(Account.class);
        Mockito.when(account.getId()).thenReturn(42L);
        Mockito.when(account.getDomainId()).thenReturn(7L);
        Mockito.when(user.getAccountId()).thenReturn(42L);
        Mockito.when(accountManager.getAccount(42L)).thenReturn(account);
    }

    @Test
    public void aDisabledDomainLosesEveryRecoveryLabsApi() {
        Mockito.doReturn(false).when(checker).enabled(7L);
        assertEquals(List.of("listVolumes", "listFileServers"), checker.getApisAllowedToUser(role(RoleType.DomainAdmin), user, apis));
        assertEquals(List.of("listVolumes", "listFileServers"), checker.getApisAllowedToUser(role(RoleType.User), user, apis));
    }

    @Test
    public void anEnabledDomainKeepsEverything() {
        Mockito.doReturn(true).when(checker).enabled(7L);
        assertSame(apis, checker.getApisAllowedToUser(role(RoleType.User), user, apis));
    }

    @Test
    public void adminsAlwaysSeeTheMenu() {
        Mockito.doReturn(false).when(checker).enabled(7L);
        assertSame(apis, checker.getApisAllowedToUser(role(RoleType.Admin), user, apis));
    }

    @Test
    public void theCheckerNeverRefusesACall() throws Exception {
        assertFalse(checker.checkAccess(user, "listRecoveryLabRuns", null));
        assertFalse(checker.checkAccess((com.cloud.user.Account) null, "listRecoveryLabRuns", null));
    }

    @Test
    public void theDefaultKeyHidesTheMenu() {
        assertFalse(checker.enabled(7L));
    }
}
