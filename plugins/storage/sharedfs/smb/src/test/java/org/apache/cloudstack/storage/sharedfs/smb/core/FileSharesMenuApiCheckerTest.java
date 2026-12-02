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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.apache.cloudstack.acl.APIAclChecker;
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

import com.cloud.user.AccountVO;
import com.cloud.user.User;
import com.cloud.user.dao.AccountDao;

@RunWith(MockitoJUnitRunner.Silent.class)
public class FileSharesMenuApiCheckerTest {
    @Mock
    private AccountDao accountDao;
    @Spy
    @InjectMocks
    private FileSharesMenuApiChecker checker;

    private final List<String> apis = List.of("listVolumes", "listFileServers", "createFileShare");
    private final User user = Mockito.mock(User.class);

    private Role role(RoleType type) {
        Role r = Mockito.mock(Role.class);
        Mockito.when(r.getRoleType()).thenReturn(type);
        return r;
    }

    @Before
    public void setUp() {
        AccountVO account = Mockito.mock(AccountVO.class);
        Mockito.when(account.getId()).thenReturn(42L);
        Mockito.when(account.getDomainId()).thenReturn(7L);
        Mockito.when(user.getAccountId()).thenReturn(42L);
        Mockito.when(accountDao.findById(42L)).thenReturn(account);
    }

    @Test
    public void itIsAnAclCheckerSoListApisConsultsIt() {
        assertTrue(APIAclChecker.class.isAssignableFrom(FileSharesMenuApiChecker.class));
    }

    @Test
    public void itNeverNarrowsTheAccountListUsedByTheRoleEscalationCheck() {
        List<String> names = List.of("listFileServers", "listVirtualMachines");
        assertEquals(names, checker.getApisAllowedToAccount(Mockito.mock(com.cloud.user.Account.class), names));
    }

    @Test
    public void aDisabledDomainLosesOnlyTheMenuApi() {
        Mockito.doReturn(false).when(checker).enabled(7L);
        assertEquals(List.of("listVolumes", "createFileShare"), checker.getApisAllowedToUser(role(RoleType.DomainAdmin), user, apis));
        assertEquals(List.of("listVolumes", "createFileShare"), checker.getApisAllowedToUser(role(RoleType.User), user, apis));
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
        assertFalse(checker.checkAccess(user, "listFileServers", null));
        assertFalse(checker.checkAccess((com.cloud.user.Account) null, "listFileServers", null));
    }

    @Test
    public void theDefaultKeyHidesTheMenu() {
        assertFalse(checker.enabled(7L));
    }
}
