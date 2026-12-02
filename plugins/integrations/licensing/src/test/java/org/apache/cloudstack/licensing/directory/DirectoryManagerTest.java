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
package org.apache.cloudstack.licensing.directory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.core.LicensingAccess;
import org.apache.cloudstack.licensing.core.LicensingAlerts;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryCredentialsResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryRefreshResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryTestResponse;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.licensing.spi.UserCount;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;

/** Sources, the daily/on-request read, failure handling (DESIGN 6.4) and the credentials command, against a fake Graph and a mocked store. */
@RunWith(MockitoJUnitRunner.Silent.class)
public class DirectoryManagerTest {
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String GROUP = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final Instant NOW = Instant.parse("2026-12-02T18:30:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-12-02");

    @Mock
    private DirectoryStore store;
    @Mock
    private ProductStore products;
    @Mock
    private LicensingAccess access;
    @Mock
    private HistoryService history;
    @Mock
    private LicensingAlerts alerts;
    @Mock
    private DomainDao domainDao;
    @Mock
    private ConfigurationDao configDao;
    @Mock
    private DirectoryScheduler scheduler;
    @Mock
    private GraphClient graph;
    @Spy
    @InjectMocks
    private DirectoryManagerImpl manager = new DirectoryManagerImpl();

    private DomainVO acme;

    private static DomainVO domain(long id, String uuid, String name) {
        DomainVO d = mock(DomainVO.class);
        when(d.getId()).thenReturn(id);
        when(d.getUuid()).thenReturn(uuid);
        when(d.getName()).thenReturn(name);
        when(d.getPath()).thenReturn("/" + name + "/");
        return d;
    }

    private static Product product(String key, String basis, String scope) {
        Product p = new Product();
        p.key = key;
        p.basis = basis;
        p.assignScope = scope;
        return p;
    }

    private static DirectorySource source(long id, long domainId, String keys) {
        DirectorySource s = new DirectorySource();
        s.id = id;
        s.uuid = "src-" + id;
        s.domainId = domainId;
        s.tenantId = TENANT;
        s.groupId = GROUP;
        s.productKeys = keys;
        s.enabled = true;
        return s;
    }

    private static Reading reading(long sourceId, String day, String status, Long count, String error) {
        Reading r = new Reading();
        r.sourceId = sourceId;
        r.day = LocalDate.parse(day);
        r.status = status;
        r.count = count;
        r.errorClass = error;
        r.readAt = NOW;
        return r;
    }

    @Before
    public void setUp() {
        acme = domain(7, "dom-acme", "Acme");
        when(domainDao.findByUuid("dom-acme")).thenReturn(acme);
        when(domainDao.findByIdIncludingRemoved(7L)).thenReturn(acme);
        when(products.latest("rds.sal")).thenReturn(product("rds.sal", "user_count", "directory"));
        when(products.latest("office.std.sal")).thenReturn(product("office.std.sal", "user_count", "directory"));
        when(products.latest("win.vm.vcpu")).thenReturn(product("win.vm.vcpu", "vm_vcpu", "os_class:windows_server"));
        when(store.insert(any(DirectorySource.class), any())).thenAnswer(i -> {
            DirectorySource s = i.getArgument(0);
            s.id = 99;
            s.uuid = "src-99";
            return s;
        });
        doReturn("client-id").when(manager).clientId();
        doReturn("SYNTHETIC-SECRET-VALUE").when(manager).clientSecret();
        doReturn(NOW).when(manager).now();
    }

    // ---------------------------------------------------------------- sources

    @Test
    public void createSourceDefaultsToRdsAndNormalisesTheIds() {
        manager.createSource("dom-acme", TENANT.toUpperCase(), GROUP, " RDS group ", null, null);
        ArgumentCaptor<DirectorySource> c = ArgumentCaptor.forClass(DirectorySource.class);
        verify(store).insert(c.capture(), any());
        assertEquals("rds.sal", c.getValue().productKeys);
        assertEquals(TENANT, c.getValue().tenantId);
        assertEquals("RDS group", c.getValue().groupName);
        assertTrue(c.getValue().enabled);
        verify(history).record(eq("directory"), eq("src-99"), eq("SOURCE.CREATE"), anyString(), any());
    }

    @Test
    public void oneGroupMayCountRdsAndOffice() {
        manager.createSource("dom-acme", TENANT, GROUP, null, "rds.sal, office.std.sal", true);
        ArgumentCaptor<DirectorySource> c = ArgumentCaptor.forClass(DirectorySource.class);
        verify(store).insert(c.capture(), any());
        assertEquals("rds.sal,office.std.sal", c.getValue().productKeys);
    }

    @Test
    public void createSourceRefusesWhatCannotBeCounted() {
        String[][] bad = {{"not-a-guid", GROUP, "rds.sal"}, {TENANT, "../users", "rds.sal"}, {TENANT, GROUP, "win.vm.vcpu"}, {TENANT, GROUP, "no.such.product"}, {TENANT, GROUP, " , "}};
        for (String[] b : bad) {
            try {
                manager.createSource("dom-acme", b[0], b[1], null, b[2], null);
                fail("expected a refusal for " + Arrays.toString(b));
            } catch (ServerApiException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().length() > 0);
            }
        }
        verify(store, never()).insert(any(DirectorySource.class), any());
    }

    @Test
    public void onlyOneActiveSourcePerDomainAndProduct() {
        when(store.activeInDomain(7L)).thenReturn(Collections.singletonList(source(1, 7, "rds.sal,office.std.sal")));
        try {
            manager.createSource("dom-acme", TENANT, GROUP, null, "office.std.sal", null);
            fail("expected a refusal");
        } catch (ServerApiException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("office.std.sal"));
        }
        when(store.activeInDomain(7L)).thenReturn(Collections.singletonList(source(1, 7, "rds.sal")));
        manager.createSource("dom-acme", TENANT, GROUP, null, "office.std.sal", null); // a different product is fine
        verify(store).insert(any(DirectorySource.class), any());
    }

    @Test
    public void everyCommandIsRootAdminOnly() {
        doThrow(new ServerApiException(org.apache.cloudstack.api.ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "admin only")).when(access).requireAdmin();
        List<Runnable> calls = new ArrayList<>();
        calls.add(() -> manager.listSources(null, null, false));
        calls.add(() -> manager.createSource("dom-acme", TENANT, GROUP, null, null, null));
        calls.add(() -> manager.updateSource("src-1", null, null, null, null, null));
        calls.add(() -> manager.deleteSource("src-1"));
        calls.add(() -> manager.testSource("src-1", null, null));
        calls.add(() -> manager.refresh(null, null));
        calls.add(() -> manager.listCounts(null, null, null, null));
        calls.add(() -> manager.updateCredentials("x", "y"));
        for (Runnable r : calls) {
            try {
                r.run();
                fail("a call was allowed");
            } catch (ServerApiException expected) {
                assertEquals("admin only", expected.getMessage());
            }
        }
        verifyNoInteractions(graph, store, configDao);
    }

    // ---------------------------------------------------------------- reads

    @Test
    public void modeOffMakesNoGraphCallAndNoStoredReading() {
        doReturn(false).when(manager).live();
        for (Runnable r : Arrays.<Runnable>asList(() -> manager.refresh(null, null), () -> manager.testSource(null, TENANT, GROUP))) {
            try {
                r.run();
                fail("expected a refusal while the mode is off");
            } catch (ServerApiException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("off"));
            }
        }
        verifyNoInteractions(graph);
        verify(store, never()).saveOk(anyLong(), any(), any(), anyLong());
        verify(store, never()).saveFailed(anyLong(), any(), any(), anyString());
    }

    @Test
    public void refreshStoresGoodAndFailedReadsAndAlertsOnTheTransition() {
        doReturn(true).when(manager).live();
        DirectorySource good = source(1, 7, "rds.sal");
        DirectorySource bad = source(2, 8, "rds.sal");
        DomainVO other = domain(8, "dom-other", "Other");
        when(domainDao.findByIdIncludingRemoved(8L)).thenReturn(other);
        when(store.sources(false)).thenReturn(Arrays.asList(good, bad));
        when(graph.countEnabledMembers("client-id", "SYNTHETIC-SECRET-VALUE", TENANT, GROUP)).thenReturn(12L).thenThrow(new GraphException("HTTP 403/Authorization_RequestDenied"));
        when(store.latest(1L)).thenReturn(reading(1, "2026-12-02", "ok", 12L, null));
        when(store.latest(2L)).thenReturn(reading(2, "2026-12-02", "failed", null, "HTTP 403/Authorization_RequestDenied"));

        SplaDirectoryRefreshResponse r = manager.refresh(null, null);

        verify(store).saveOk(1L, TODAY, NOW, 12L);
        verify(store).saveFailed(2L, TODAY, NOW, "HTTP 403/Authorization_RequestDenied");
        verify(store, times(1)).saveOk(anyLong(), any(), any(), anyLong());
        assertEquals(2, (int) r.getSources());
        assertEquals(1, (int) r.getOk());
        assertEquals(1, (int) r.getFailed());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Set<String>> members = ArgumentCaptor.forClass(Set.class);
        verify(alerts).raiseOnSet(eq("directory.read"), members.capture(), eq("Directory read failing"), any());
        assertEquals(Collections.singleton("Other"), members.getValue());
    }

    @Test
    public void aRecoveredSourceEmptiesTheFailingSet() {
        doReturn(true).when(manager).live();
        DirectorySource s = source(1, 7, "rds.sal");
        when(store.sources(false)).thenReturn(Collections.singletonList(s));
        when(graph.countEnabledMembers(anyString(), anyString(), anyString(), anyString())).thenReturn(30L);
        when(store.latest(1L)).thenReturn(reading(1, "2026-12-02", "ok", 30L, null));
        manager.refresh(null, null);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Set<String>> members = ArgumentCaptor.forClass(Set.class);
        verify(alerts).raiseOnSet(eq("directory.read"), members.capture(), anyString(), any());
        assertTrue("an empty set is the recovery", members.getValue().isEmpty());
    }

    @Test
    public void testSourceReturnsACountAndStoresNothing() {
        doReturn(true).when(manager).live();
        when(graph.countEnabledMembers(anyString(), anyString(), eq(TENANT), eq(GROUP))).thenReturn(12L).thenThrow(new GraphException("HTTP 404/Request_ResourceNotFound"));
        SplaDirectoryTestResponse ok = manager.testSource(null, TENANT, GROUP);
        assertEquals("ok", ok.getStatus());
        assertEquals(12L, (long) ok.getCount());
        SplaDirectoryTestResponse failed = manager.testSource(null, TENANT, GROUP);
        assertEquals("failed", failed.getStatus());
        assertEquals("HTTP 404/Request_ResourceNotFound", failed.getErrorClass());
        verify(store, never()).saveOk(anyLong(), any(), any(), anyLong());
        verify(store, never()).saveFailed(anyLong(), any(), any(), anyString());
        verify(alerts, never()).raiseOnSet(anyString(), any(), anyString(), any());
    }

    @Test
    public void theDailyJobReadsOnlySourcesWithoutATodayRow() {
        DirectorySource done = source(1, 7, "rds.sal");
        DirectorySource due = source(2, 7, "office.std.sal");
        DirectorySource off = source(3, 7, "x");
        off.enabled = false;
        when(store.sources(false)).thenReturn(Arrays.asList(done, due, off));
        when(store.reading(1L, TODAY)).thenReturn(reading(1, "2026-12-02", "failed", null, "HTTP 403"));
        when(graph.countEnabledMembers(anyString(), anyString(), anyString(), anyString())).thenReturn(5L);
        manager.readDue(NOW);
        verify(graph, times(1)).countEnabledMembers(anyString(), anyString(), anyString(), anyString());
        verify(store).saveOk(2L, TODAY, NOW, 5L);
    }

    @Test
    public void failingDaysCountsConsecutiveFailedDaysOnly() {
        DirectorySource s = source(1, 7, "rds.sal");
        when(store.recent(1L, 30)).thenReturn(Arrays.asList(reading(1, "2026-12-02", "failed", null, "x"), reading(1, "2026-12-01", "failed", null, "x"),
                reading(1, "2026-11-30", "failed", null, "x"), reading(1, "2026-11-29", "ok", 4L, null)));
        assertEquals(3, manager.failingDays(s));
        when(store.recent(1L, 30)).thenReturn(Arrays.asList(reading(1, "2026-12-02", "failed", null, "x"), reading(1, "2026-11-30", "failed", null, "x")));
        assertEquals("a missing day breaks the run", 1, manager.failingDays(s));
        when(store.recent(1L, 30)).thenReturn(Collections.singletonList(reading(1, "2026-12-02", "ok", 4L, null)));
        assertEquals(0, manager.failingDays(s));
    }

    @Test
    public void aStillFailingSourceGetsADailyReminderAfterThreeDays() {
        DirectorySource s = source(1, 7, "rds.sal");
        when(store.sources(false)).thenReturn(Collections.singletonList(s));
        when(store.recent(1L, 30)).thenReturn(Arrays.asList(reading(1, "2026-12-02", "failed", null, "x"), reading(1, "2026-12-01", "failed", null, "x")));
        manager.persistentFailures();
        verify(alerts, never()).raise(anyString(), anyString());
        when(store.recent(1L, 30)).thenReturn(Arrays.asList(reading(1, "2026-12-02", "failed", null, "x"), reading(1, "2026-12-01", "failed", null, "x"),
                reading(1, "2026-11-30", "failed", null, "x")));
        manager.persistentFailures();
        verify(alerts).raise(eq("Directory read still failing"), contains("Acme"));
    }

    private static String contains(String part) {
        return org.mockito.ArgumentMatchers.argThat(s -> s != null && s.contains(part));
    }

    // ---------------------------------------------------------------- the evaluator's view (DESIGN 6.4)

    @Test
    public void providerFlagsACarriedForwardCountStaleAndReturnsNoCountWhenNeverRead() {
        DirectoryUserCountProvider p = new DirectoryUserCountProvider();
        try {
            java.lang.reflect.Field f = DirectoryUserCountProvider.class.getDeclaredField("store");
            f.setAccessible(true);
            f.set(p, store);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        when(store.countForDay(7L, "rds.sal", TODAY)).thenReturn(java.util.Optional.of(reading(5, "2026-12-02", "ok", 12L, null)));
        when(store.countForDay(7L, "office.std.sal", TODAY)).thenReturn(java.util.Optional.of(reading(5, "2026-11-30", "ok", 9L, null)));
        when(store.countForDay(8L, "rds.sal", TODAY)).thenReturn(java.util.Optional.empty());

        UserCount today = p.count(7L, "rds.sal", TODAY).get();
        assertEquals(12L, today.count());
        assertEquals(5L, today.sourceId());
        assertFalse("a read on the day itself is current", today.stale());

        UserCount carried = p.count(7L, "office.std.sal", TODAY).get();
        assertEquals(9L, carried.count());
        assertTrue("an earlier read is carried forward and flagged", carried.stale());

        assertFalse("never zero: no good read means no count", p.count(8L, "rds.sal", TODAY).isPresent());
    }

    // ---------------------------------------------------------------- credentials (DESIGN 2.4)

    @Test
    public void theSecretIsStoredEncryptedAndNeverEchoedLoggedOrRecorded() {
        doReturn(true).when(manager).live();
        String secret = "SYNTHETIC-SECRET-VALUE";
        SplaDirectoryCredentialsResponse r = manager.updateCredentials("client-id", secret);

        verify(configDao).update("licensing.graph.client.id", "client-id");
        verify(configDao).update("licensing.graph.client.secret", "Secure", secret);
        verify(graph).invalidate();
        assertTrue(r.getSecretSet());
        assertEquals("client-id", r.getClientId());
        assertEquals("live", r.getMode());
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(history).record(eq("directory"), eq("credentials"), anyString(), text.capture(), any());
        assertFalse(text.getValue().contains(secret));
        assertFalse(r.toString().contains(secret));
    }

    @Test
    public void noParameterReportsTheStateAndWritesNothing() {
        SplaDirectoryCredentialsResponse r = manager.updateCredentials(null, null);
        assertEquals("client-id", r.getClientId());
        assertTrue(r.getSecretSet());
        verifyNoInteractions(configDao, history);
        verify(graph, never()).invalidate();
    }
}
