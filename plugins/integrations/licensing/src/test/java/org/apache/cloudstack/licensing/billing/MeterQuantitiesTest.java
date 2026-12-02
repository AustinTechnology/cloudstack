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

import static org.apache.cloudstack.licensing.billing.BillingTestData.period;
import static org.apache.cloudstack.licensing.billing.BillingTestData.product;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.licensing.billing.MeterQuantities.Qty;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.engine.UsageManager.ProductPeriod;
import org.junit.Test;

public class MeterQuantitiesTest {

    private static String show(List<Qty> q) {
        StringBuilder sb = new StringBuilder();
        for (Qty x : q) {
            sb.append(x.domainId).append(':').append(x.meterKey).append('=').append(x.quantity.toPlainString()).append(' ');
        }
        return sb.toString().trim();
    }

    @Test
    public void roundsUpAfterTheDivisorAndLeavesTheAustinTotalOut() {
        Product p = product("rds.sal", "spla.rds", 10, true, "last_day");
        List<Qty> q = MeterQuantities.compute(Collections.singletonList(period(p, 7, 11)));
        assertEquals("7:spla.rds=2", show(q));
        assertEquals(0, new BigDecimal("11").compareTo(q.get(0).raw));
    }

    @Test
    public void vcpuPerDomainSumsUnitsAndMeterDivisorOneKeepsTheQuantity() {
        Product p = product("win.vm.core2", "spla.win.vcpu", 1, true, "any_day");
        List<Qty> q = MeterQuantities.compute(Collections.singletonList(period(p, 5, 8, 8, 16)));
        assertEquals("5:spla.win.vcpu=32", show(q));
    }

    @Test
    public void productsWithoutBillingBasisOrMeterAreSkipped() {
        Product notBillable = product("win.std.core", "spla.std", 1, false, "any_day");
        Product noMeter = product("sql.std.core", null, 1, true, "any_day");
        assertTrue(MeterQuantities.compute(Arrays.asList(period(notBillable, 5, 8), period(noMeter, 5, 8))).isEmpty());
    }

    @Test
    public void productsSharingAMeterAreAddedAfterTheirOwnRounding() {
        Product a = product("a", "spla.x", 10, true, "any_day");
        Product b = product("b", "spla.x", 10, true, "any_day");
        List<Qty> q = MeterQuantities.compute(Arrays.asList(period(a, 5, 3), period(b, 5, 3)));
        assertEquals("5:spla.x=2", show(q));
    }

    @Test
    public void zeroQuantitiesAreNotRows() {
        Product p = product("win.vm.core2", "spla.win.vcpu", 1, true, "any_day");
        assertTrue(MeterQuantities.compute(Collections.singletonList(period(p, 5, 0))).isEmpty());
        assertEquals(0, MeterQuantities.metered(new BigDecimal("-1"), 1).signum());
    }

    @Test
    public void theKeyDependsOnTheContentNotTheOrder() {
        Product p = product("win.vm.core2", "spla.win.vcpu", 1, true, "any_day");
        ProductPeriod d5 = period(p, 5, 8);
        ProductPeriod d6 = period(p, 6, 16);
        List<Qty> one = MeterQuantities.compute(Arrays.asList(d5, d6));
        List<Qty> two = MeterQuantities.compute(Arrays.asList(d6, d5));
        assertEquals(MeterQuantities.snapshotKey("halo:2027-01", one), MeterQuantities.snapshotKey("halo:2027-01", two));
        assertNotEquals(MeterQuantities.snapshotKey("halo:2027-01", one), MeterQuantities.snapshotKey("halo:2027-02", one));
        assertNotEquals(MeterQuantities.snapshotKey("halo:2027-01", one), MeterQuantities.snapshotKey("halo:2027-01", MeterQuantities.compute(Collections.singletonList(d5))));
    }

    @Test
    public void emptyKeyAndPeriodOfKey() {
        String k = MeterQuantities.snapshotKey("halo:2027-01", new ArrayList<Qty>());
        assertTrue(MeterQuantities.isEmptyKey("halo:2027-01", k));
        assertFalse(MeterQuantities.isEmptyKey("halo:2027-02", k));
        assertEquals("halo:2027-01", MeterQuantities.periodOfKey(k));
        assertEquals(null, MeterQuantities.periodOfKey("voice:abc"));
        assertTrue(k.length() <= 64);
    }
}
