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
package org.apache.cloudstack.licensing.billing;

import static org.apache.cloudstack.licensing.billing.BillingTestData.noCount;
import static org.apache.cloudstack.licensing.billing.BillingTestData.period;
import static org.apache.cloudstack.licensing.billing.BillingTestData.product;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.engine.UsageManager;
import org.junit.Before;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

public class LicensingMeterSourceTest {
    private static final BillingPeriod JAN = new BillingPeriod("halo:2027-01", Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"));

    private UsageManager usage;
    private ProductStore products;
    private BillingStore store;
    private HistoryService history;
    private String start = "halo:2027-01";
    private LicensingMeterSource source;

    private static void set(Object o, String field, Object v) throws Exception {
        Field f = LicensingMeterSource.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, v);
    }

    @Before
    public void setUp() throws Exception {
        usage = mock(UsageManager.class);
        products = mock(ProductStore.class);
        store = mock(BillingStore.class);
        history = mock(HistoryService.class);
        source = new LicensingMeterSource() {
            @Override
            String startKey() {
                return start;
            }
        };
        set(source, "usage", usage);
        set(source, "products", products);
        set(source, "store", store);
        set(source, "history", history);
        when(usage.dayClosed(LocalDate.parse("2027-01-31"))).thenReturn(true);
    }

    @Test
    public void metersAreQuantityMetersOfBillableProductsOnce() {
        Product vcpu = product("win.vm.core2", "spla.win.vcpu", 1, true, "any_day");
        Product vcpu2 = product("win.vm.core2", "spla.win.vcpu", 1, true, "any_day");
        vcpu2.version = 2;
        Product report = product("win.std.core", "spla.std", 1, false, null);
        when(products.all()).thenReturn(Arrays.asList(vcpu, vcpu2, report));
        List<MeterDef> m = source.meters();
        assertEquals(1, m.size());
        assertEquals("spla.win.vcpu", m.get(0).meterKey());
        assertEquals(MeterDef.Kind.QUANTITY, m.get(0).kind());
        assertEquals("licensing", source.key());
    }

    @Test
    public void readyWhenStartedClosedAndCounted() {
        Product rds = product("rds.sal", "spla.rds", 1, true, "last_day");
        when(usage.periodResults("halo:2027-01", PeriodQuantities.Kind.BILL, Collections.singleton(5L), null)).thenReturn(Collections.singletonList(period(rds, 5, 3)));
        assertTrue(source.ready(JAN, 5).isReady());
    }

    @Test
    public void blockedWithEveryReason() {
        start = "";
        assertTrue(source.ready(JAN, 5).reasons().get(0).contains("licensing.billing.start is not set"));
        start = "halo:2027-02";
        assertTrue(source.ready(JAN, 5).reasons().get(0).contains("before licensing.billing.start"));
        start = "halo:2027-01";
        when(usage.dayClosed(LocalDate.parse("2027-01-31"))).thenReturn(false);
        Product rds = product("rds.sal", "spla.rds", 1, true, "last_day");
        when(usage.periodResults("halo:2027-01", PeriodQuantities.Kind.BILL, Collections.singleton(5L), null)).thenReturn(Collections.singletonList(noCount(rds, 5, 3)));
        List<String> why = source.ready(JAN, 5).reasons();
        assertEquals(2, why.size());
        assertTrue(why.get(0), why.get(0).contains("2027-01-31"));
        assertTrue(why.get(1), why.get(1).contains("3 day(s) without a directory count"));
    }

    @Test
    public void readStoresTheSnapshotAndReturnsQuantityRows() {
        Product vcpu = product("win.vm.core2", "spla.win.vcpu", 1, true, "any_day");
        when(usage.periodResults("halo:2027-01", PeriodQuantities.Kind.BILL, null, null)).thenReturn(Arrays.asList(period(vcpu, 5, 8, 8), period(vcpu, 6, 8)));
        BillingMeterSource.Snapshot s = source.read(JAN);
        assertEquals(2, s.rows().size());
        assertEquals(5L, s.rows().get(0).domainId());
        assertEquals(0, java.math.BigDecimal.valueOf(16).compareTo(s.rows().get(0).quantity()));
        assertEquals(null, s.rows().get(0).unitPriceEx());
        assertTrue(s.snapshotKey().startsWith("lic:halo:2027-01:"));
        verify(store).save(eq("halo:2027-01"), eq(s.snapshotKey()), any());
    }

    @Test
    public void appliedMarksTheRowsAndRecordsHistoryOnlyWhenSomethingChanged() {
        String key = "lic:halo:2027-01:0123456789abcdef";
        Set<Long> domains = new HashSet<>(Arrays.asList(5L));
        when(store.rowsOfKey(key)).thenReturn(2L);
        when(store.apply("halo:2027-01", key, "run-1", domains)).thenReturn(1, 0);
        source.applied(key, "run-1", domains);
        source.applied(key, "run-1", domains);
        verify(history, org.mockito.Mockito.times(1)).record(eq("billsnapshot"), eq(key), anyString(), anyString(), any());
    }

    @Test
    public void appliedRefusesAnUnknownOrSupersededSnapshot() {
        Set<Long> domains = Collections.singleton(5L);
        try {
            source.applied("lic:halo:2027-01:ffffffffffffffff", "run-1", domains);
            fail("unknown snapshot");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("Unknown Licensing snapshot"));
        }
        String key = "lic:halo:2027-01:0123456789abcdef";
        when(store.rowsOfKey(key)).thenReturn(1L);
        when(store.apply("halo:2027-01", key, "run-2", domains)).thenThrow(new IllegalStateException("was superseded"));
        try {
            source.applied(key, "run-2", domains);
            fail("superseded");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("superseded"));
        }
        try {
            source.applied("voice:other", "run-3", domains);
            fail("foreign key");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("Not a Licensing snapshot key"));
        }
    }

    @Test
    public void anEmptyReadCanBeAppliedWithoutRows() {
        String empty = MeterQuantities.snapshotKey("halo:2027-01", Collections.<MeterQuantities.Qty>emptyList());
        when(store.rowsOfKey(empty)).thenReturn(0L);
        source.applied(empty, "run-1", Collections.singleton(5L));
        verify(history, never()).record(anyString(), anyString(), anyString(), anyString(), any());
    }
}
