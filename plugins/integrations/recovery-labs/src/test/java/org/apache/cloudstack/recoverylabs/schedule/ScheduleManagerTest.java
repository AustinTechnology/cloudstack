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
package org.apache.cloudstack.recoverylabs.schedule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.Harness;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.schedule.api.response.RecoveryLabScheduleResponse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;

/** The four commands' rules: who may do what, the cron checks, pause and resume, History. The caller's role is scripted on the mocked RlAccess. */
public class ScheduleManagerTest {
    private Harness h;
    private MemScheduleStore store;
    private ScheduleManagerImpl mgr;
    private RlAccess access;
    private AccountManager accounts;
    private boolean customerSwitch;
    private String jobUuid;

    private final ScheduleSettings settings = new ScheduleSettings() {
        @Override
        public ZoneId zone() {
            return ZoneId.of("Australia/Perth");
        }

        @Override
        public int minIntervalMinutes() {
            return 60;
        }

        @Override
        public boolean customerScheduleEnabled(long domainId) {
            return customerSwitch && domainId == 5;
        }
    };

    @Before
    public void setUp() {
        h = new Harness();
        h.seed("stop_dependents", new String[] {"web", "1", "true"});
        jobUuid = h.job.uuid;
        store = new MemScheduleStore();
        access = mock(RlAccess.class);
        accounts = mock(AccountManager.class);
        DomainDao domains = mock(DomainDao.class);
        DomainVO d = mock(DomainVO.class);
        when(d.getName()).thenReturn("Customer A");
        when(d.getUuid()).thenReturn("dom-uuid-5");
        when(domains.findById(5L)).thenReturn(d);
        when(access.callerUserId()).thenReturn(11L);
        Account acct = mock(Account.class);
        when(acct.getId()).thenReturn(3L);
        CallContext.register(mock(User.class), acct);
        mgr = new ScheduleManagerImpl(store, h.store, access, h.history, domains, accounts, settings, h.clock);
        asRootAdmin();
    }

    @After
    public void tearDown() {
        CallContext.unregister();
    }

    private void asRootAdmin() {
        when(access.isRootAdmin()).thenReturn(true);
        when(access.mayRead(anyLong())).thenReturn(true);
    }

    private void asDomainAdmin(boolean switchOn) {
        when(access.isRootAdmin()).thenReturn(false);
        when(accounts.isDomainAdmin(3L)).thenReturn(true);
        when(access.mayRead(5L)).thenReturn(true);
        customerSwitch = switchOn;
    }

    private void asUser() {
        when(access.isRootAdmin()).thenReturn(false);
        when(accounts.isDomainAdmin(3L)).thenReturn(false);
        when(access.mayRead(5L)).thenReturn(true);
        customerSwitch = true;
    }

    private static ScheduleService.Params create(String job, String cron) {
        ScheduleService.Params p = new ScheduleService.Params();
        p.verificationJobId = job;
        p.cron = cron;
        return p;
    }

    /** The response fields are private with setters only (as in the other lanes), so a test reads them by name. */
    private static Object field(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static String refused(Runnable r) {
        try {
            r.run();
            return null;
        } catch (ServerApiException e) {
            return e.getDescription();
        }
    }

    private List<String> events() {
        return h.store.listHistory("job", jobUuid, 100).stream().map(r -> r.eventType + ": " + r.description).collect(Collectors.toList());
    }

    @Test
    public void aRootAdminCreatesAScheduleWithItsFirstFireInPerthTime() {
        RecoveryLabScheduleResponse r = mgr.createSchedule(create(jobUuid, " 0  2 * * * "));
        assertEquals("0 2 * * *", field(r, "cron"));
        assertEquals("Active", field(r, "state"));
        assertEquals("2026-12-03 02:00 AWST", field(r, "nextFireShown"));
        assertEquals("Customer A weekly", field(r, "verificationJobName"));
        assertEquals("Customer A", field(r, "domain"));
        assertEquals(Integer.valueOf(120), field(r, "windowEndMinutes"));
        Schedule s = store.list().get(0);
        assertEquals(Instant.parse("2026-12-02T18:00:00Z"), s.nextFire);
        assertEquals(Long.valueOf(11L), s.createdBy);
        assertTrue(events().get(0), events().get(0).startsWith("SCHEDULE_CREATED: Schedule 0 2 * * * (Australia/Perth) added, Active, window 120 min, next run 2026-12-03 02:00 AWST"));
    }

    @Test
    public void aCronUnderTheMinimumGapOrNotFiveFieldsIsRefusedAndNothingIsStored() {
        assertTrue(refused(() -> mgr.createSchedule(create(jobUuid, "*/30 * * * *"))).contains("30 minutes apart"));
        assertTrue(refused(() -> mgr.createSchedule(create(jobUuid, "0 0 2 * * *"))).contains("five fields"));
        assertTrue(refused(() -> mgr.createSchedule(create("no-such-job", "0 2 * * *"))).contains("Unknown verification job"));
        assertTrue(store.list().isEmpty());
        assertTrue(events().isEmpty());
    }

    @Test
    public void windowAndStateAreChecked() {
        ScheduleService.Params p = create(jobUuid, "0 2 * * *");
        p.windowEndMinutes = 4;
        assertTrue(refused(() -> mgr.createSchedule(p)).contains("between 5 and 1440"));
        p.windowEndMinutes = 1441;
        assertTrue(refused(() -> mgr.createSchedule(p)).contains("between 5 and 1440"));
        p.windowEndMinutes = 30;
        p.state = "Sleeping";
        assertTrue(refused(() -> mgr.createSchedule(p)).contains("Active or Paused"));
        p.state = "paused";
        RecoveryLabScheduleResponse r = mgr.createSchedule(p);
        assertEquals("Paused", field(r, "state"));
        assertNull("a paused schedule has no next fire", store.list().get(0).nextFire);
    }

    @Test
    public void aDomainAdminNeedsTheDomainSwitch() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        String uuid = store.list().get(0).uuid;
        asDomainAdmin(false);
        String m = refused(() -> mgr.createSchedule(create(jobUuid, "0 3 * * *")));
        assertTrue(m, m.contains("recoverylabs.customer.schedule.enabled is false"));
        assertTrue(refused(() -> mgr.deleteSchedule(uuid)).contains("not enabled"));
        ScheduleService.Params pause = new ScheduleService.Params();
        pause.state = "Paused";
        assertTrue(refused(() -> mgr.updateSchedule(uuid, pause)).contains("not enabled"));
        assertEquals(1, store.list().size());
        assertEquals("a Domain Admin still reads", 1, mgr.listSchedules(null, null, null).size());

        asDomainAdmin(true);
        mgr.createSchedule(create(jobUuid, "0 3 * * *"));
        mgr.updateSchedule(uuid, pause);
        mgr.deleteSchedule(uuid);
        assertEquals(1, store.list().size());
    }

    @Test
    public void aUserNeverChanges() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        asUser();
        assertTrue(refused(() -> mgr.createSchedule(create(jobUuid, "0 3 * * *"))).contains("read-only"));
        assertEquals(1, mgr.listSchedules(null, null, null).size());
    }

    @Test
    public void aDomainAdminOfAnotherDomainIsRefusedByCoreAccess() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        asDomainAdmin(true);
        doThrow(new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "This Recovery Labs item is not visible to your domain")).when(access).requireRead(5L);
        when(access.mayRead(5L)).thenReturn(false);
        assertTrue(refused(() -> mgr.createSchedule(create(jobUuid, "0 3 * * *"))).contains("not visible"));
        assertTrue("and does not list it", mgr.listSchedules(null, null, null).isEmpty());
    }

    @Test
    public void listFiltersByIdJobAndDomain() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        mgr.createSchedule(create(jobUuid, "0 14 * * 1"));
        String second = store.list().get(1).uuid;
        assertEquals(2, mgr.listSchedules(null, null, null).size());
        assertEquals(1, mgr.listSchedules(second, null, null).size());
        assertEquals(2, mgr.listSchedules(null, jobUuid, null).size());
        assertEquals(0, mgr.listSchedules(null, "other", null).size());
        assertEquals(0, mgr.listSchedules(null, null, 9L).size());
        assertEquals(2, mgr.listSchedules(null, null, 5L).size());
    }

    @Test
    public void pauseClearsTheNextFireAndResumeComputesItAgain() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        String uuid = store.list().get(0).uuid;
        ScheduleService.Params p = new ScheduleService.Params();
        p.state = "Paused";
        RecoveryLabScheduleResponse r = mgr.updateSchedule(uuid, p);
        assertEquals("Paused", field(r, "state"));
        assertNull(store.list().get(0).nextFire);
        h.clock.advance(Duration.ofDays(3));
        p.state = "Active";
        r = mgr.updateSchedule(uuid, p);
        assertEquals("the resume does not replay what fired meanwhile", Instant.parse("2026-12-05T18:00:00Z"), store.list().get(0).nextFire);
        assertEquals("2026-12-06 02:00 AWST", field(r, "nextFireShown"));
        List<String> ev = events();
        assertTrue(ev.toString(), ev.stream().anyMatch(e -> e.startsWith("SCHEDULE_PAUSED")));
        assertTrue(ev.toString(), ev.stream().anyMatch(e -> e.startsWith("SCHEDULE_RESUMED")));
    }

    @Test
    public void changingTheCronRechecksAndRecomputes() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        String uuid = store.list().get(0).uuid;
        ScheduleService.Params bad = new ScheduleService.Params();
        bad.cron = "0,10 * * * *";
        assertTrue(refused(() -> mgr.updateSchedule(uuid, bad)).contains("50 minutes apart"));
        assertEquals("0 2 * * *", store.list().get(0).cron);
        ScheduleService.Params ok = new ScheduleService.Params();
        ok.cron = "0 3 * * *";
        ok.windowEndMinutes = 45;
        mgr.updateSchedule(uuid, ok);
        Schedule s = store.list().get(0);
        assertEquals("0 3 * * *", s.cron);
        assertEquals(45, s.windowEndMinutes);
        assertEquals(Instant.parse("2026-12-02T19:00:00Z"), s.nextFire);
        assertTrue(events().stream().anyMatch(e -> e.startsWith("SCHEDULE_UPDATED: Schedule changed: cron 0 3 * * *, window 45 min")));
    }

    @Test
    public void anEditNeverLosesAPendingRun() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        Schedule s = store.list().get(0);
        store.setRun(s.id, 77L);
        ScheduleService.Params p = new ScheduleService.Params();
        p.windowEndMinutes = 60;
        mgr.updateSchedule(s.uuid, p);
        Schedule after = store.list().get(0);
        assertTrue(after.pending);
        assertEquals(Long.valueOf(77L), after.lastRunId);
    }

    @Test
    public void deleteRemovesTheRowAndRecordsIt() {
        mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        String uuid = store.list().get(0).uuid;
        mgr.deleteSchedule(uuid);
        assertTrue(store.list().isEmpty());
        assertTrue(events().stream().anyMatch(e -> e.startsWith("SCHEDULE_DELETED: Schedule 0 2 * * * deleted")));
        assertTrue(refused(() -> mgr.deleteSchedule(uuid)).contains("Unknown schedule"));
    }

    @Test
    public void theResponseNamesTheJobAndDomainNextToTheUuids() {
        RecoveryLabScheduleResponse r = mgr.createSchedule(create(jobUuid, "0 2 * * *"));
        assertEquals(jobUuid, field(r, "verificationJobId"));
        assertEquals("dom-uuid-5", field(r, "domainId"));
        assertFalse(((String) field(r, "verificationJobName")).isEmpty());
    }

    @Test
    public void unknownScheduleIsAParameterError() {
        try {
            mgr.updateSchedule("nope", new ScheduleService.Params());
            fail();
        } catch (ServerApiException e) {
            assertEquals(ApiErrorCode.PARAM_ERROR, e.getErrorCode());
        }
    }
}
