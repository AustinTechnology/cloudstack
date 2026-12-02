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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.util.List;

import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSLifeCycle.Operation;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

public class FileSharesAccessTest {
    private static final long DOMAIN = 5L;

    private AccountManager accountMgr;
    private DomainDao domainDao;
    private FileSharesAccess access;
    private SharedFS fs;

    private Account account(long id, boolean root, boolean domainAdmin, boolean resourceAdmin) {
        Account a = mock(Account.class);
        when(a.getId()).thenReturn(id);
        when(a.getDomainId()).thenReturn(DOMAIN);
        when(accountMgr.isRootAdmin(id)).thenReturn(root);
        when(accountMgr.isDomainAdmin(id)).thenReturn(domainAdmin);
        when(accountMgr.isResourceDomainAdmin(id)).thenReturn(resourceAdmin);
        return a;
    }

    @Before
    public void setUp() {
        accountMgr = mock(AccountManager.class);
        domainDao = mock(DomainDao.class);
        access = spy(new FileSharesAccess());
        ReflectionTestUtils.setField(access, "accountMgr", accountMgr);
        ReflectionTestUtils.setField(access, "domainDao", domainDao);
        fs = mock(SharedFS.class);
        when(fs.getDomainId()).thenReturn(DOMAIN);
    }

    private void enabled(boolean on) {
        doReturn(on).when(access).enabled(DOMAIN);
    }

    @Test
    public void rootAdminAndTheSystemAccountMayDoEverythingEvenWhenTheDomainIsOff() {
        enabled(false);
        Account root = account(2, true, false, false);
        Account system = account(Account.ACCOUNT_ID_SYSTEM, false, false, false);
        for (Operation op : Operation.values()) {
            access.authorize(fs, op, root);
            access.authorize(fs, op, system);
        }
        access.requireManage(root, DOMAIN);
    }

    @Test
    public void domainAdminOfAnEnabledDomainMayDoEverythingButRecoverAndExpunge() {
        enabled(true);
        for (Account a : new Account[] {account(10, false, true, false), account(11, false, false, true)}) {
            for (Operation op : Operation.values()) {
                if (op == Operation.RECOVER || op == Operation.EXPUNGE) {
                    PermissionDeniedException e = assertThrows(PermissionDeniedException.class, () -> access.authorize(fs, op, a));
                    assertTrue(e.getMessage(), e.getMessage().contains("root admin"));
                } else {
                    access.authorize(fs, op, a);
                }
            }
        }
    }

    @Test
    public void everyOperationIsRefusedWhenTheDomainIsOff() {
        enabled(false);
        Account da = account(10, false, true, false);
        for (Operation op : Operation.values()) {
            PermissionDeniedException e = assertThrows(PermissionDeniedException.class, () -> access.authorize(fs, op, da));
            assertEquals(FileSharesAccess.DISABLED, e.getMessage());
        }
        assertThrows(PermissionDeniedException.class, () -> access.requireManage(da, DOMAIN));
    }

    @Test
    public void aUserIsRefusedEveryOperationEvenInAnEnabledDomain() {
        enabled(true);
        Account user = account(20, false, false, false);
        for (Operation op : Operation.values()) {
            assertThrows(PermissionDeniedException.class, () -> access.authorize(fs, op, user));
        }
        assertThrows(PermissionDeniedException.class, () -> access.requireManage(user, DOMAIN));
    }

    @Test
    public void listingIsScopedByRole() {
        Account root = account(2, true, false, false);
        Account da = account(10, false, true, false);
        Account user = account(20, false, false, false);
        DomainVO own = mock(DomainVO.class);
        DomainVO child = mock(DomainVO.class);
        when(own.getId()).thenReturn(DOMAIN);
        when(own.getPath()).thenReturn("/a/");
        when(child.getId()).thenReturn(6L);
        when(domainDao.findById(DOMAIN)).thenReturn(own);
        when(domainDao.findAllChildren("/a/", DOMAIN)).thenReturn(List.of(child));

        assertNull(access.visibleDomainIds(root));
        assertNull(access.restrictToAccount(root));
        assertEquals(List.of(DOMAIN, 6L), access.visibleDomainIds(da));
        assertNull(access.restrictToAccount(da));
        assertEquals(List.of(DOMAIN), access.visibleDomainIds(user));
        assertEquals(Long.valueOf(20), access.restrictToAccount(user));
    }

    @Test
    public void theEnableKeyIsOffByDefault() {
        assertEquals(false, new FileSharesAccess().enabled(DOMAIN));
    }
}
