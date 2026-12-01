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
package org.apache.cloudstack.voice.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.junit.Before;
import org.junit.Test;

import com.cloud.domain.dao.DomainDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

/** The role rules of DESIGN 5.1: C (read), E (edit) and E[key] (edit when the domain switch is on), over Root Admin, Domain Admin and User. */
public class VoiceAccessTest {
    private static final long ACME = 7;
    private static final long SUB = 8;
    private static final long OTHER = 9;

    private AccountManager accounts;
    private DomainDao domains;
    private Account me;
    private boolean enabled;
    private boolean switchOn;

    private VoiceAccessImpl access;

    @Before
    public void setUp() throws Exception {
        accounts = mock(AccountManager.class);
        domains = mock(DomainDao.class);
        me = mock(Account.class);
        when(me.getId()).thenReturn(42L);
        when(me.getDomainId()).thenReturn(ACME);
        when(domains.isChildDomain(ACME, SUB)).thenReturn(true);
        enabled = true;
        switchOn = false;
        access = new VoiceAccessImpl() {
            @Override
            protected Account caller() {
                return me;
            }

            @Override
            protected boolean voiceEnabled(long domainId) {
                return enabled;
            }

            @Override
            protected boolean switchOn(ConfigKey<Boolean> key, long domainId) {
                return switchOn;
            }
        };
        set("accountManager", accounts);
        set("domainDao", domains);
    }

    private void set(String field, Object v) throws Exception {
        Field f = VoiceAccessImpl.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(access, v);
    }

    private void role(boolean root, boolean domainAdmin) {
        when(accounts.isRootAdmin(42L)).thenReturn(root);
        when(accounts.isDomainAdmin(42L)).thenReturn(domainAdmin);
    }

    private void refused(Runnable r, String contains) {
        try {
            r.run();
            fail("expected a refusal containing: " + contains);
        } catch (ServerApiException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(contains));
        }
    }

    @Test
    public void readIsOwnDomainPlusChildrenForADomainAdminAndOwnDomainForAUser() {
        role(false, true);
        assertTrue(access.mayRead(ACME));
        assertTrue("a Domain Admin sees its children", access.mayRead(SUB));
        assertFalse(access.mayRead(OTHER));
        assertFalse("an unassigned subject is Root Admin only", access.mayRead(null));
        role(false, false);
        assertTrue(access.mayRead(ACME));
        assertFalse("a User does not see child domains", access.mayRead(SUB));
        role(true, false);
        assertTrue(access.mayRead(OTHER));
        assertTrue(access.mayRead(null));
    }

    @Test
    public void voiceMustBeEnabledForTheDomainExceptForAdmins() {
        enabled = false;
        role(false, true);
        assertFalse(access.mayRead(ACME));
        refused(() -> access.requireRead(ACME), "Voice is not enabled for this domain");
        role(true, false);
        access.requireRead(ACME);
    }

    @Test
    public void usersAreReadOnlyAndDomainAdminsEdit() {
        role(false, false);
        access.requireRead(ACME);
        refused(() -> access.requireEdit(ACME), "read-only");
        role(false, true);
        access.requireEdit(ACME);
        access.requireEdit(SUB);
        refused(() -> access.requireEdit(OTHER), "not visible");
    }

    @Test
    public void aSwitchedActionIsAdminOnlyUntilTheDomainTurnsItOn() {
        ConfigKey<Boolean> key = VoiceConfig.SelfServiceTrunkEdit;
        role(false, true);
        refused(() -> access.requireSwitch(ACME, key), "voice.selfservice.trunk.edit is false");
        switchOn = true;
        access.requireSwitch(ACME, key);
        role(false, false);
        refused(() -> access.requireSwitch(ACME, key), "read-only");
        switchOn = false;
        role(true, false);
        access.requireSwitch(ACME, key);
    }
}
