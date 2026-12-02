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
package org.apache.cloudstack.licensing.engine;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/** The worked cases of DESIGN 7.4 (lab step 4 asserts the same numbers). */
public class PeriodQuantitiesTest {
    private static final List<LocalDate> DAYS = PeriodQuantities.days(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-31"));

    private static BigDecimal q(Map<Long, PeriodQuantities.Result> m, long domain) {
        return m.get(domain).quantity;
    }

    private static void assertQty(double expected, BigDecimal actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(actual));
    }

    private static List<UnitRow> days(String product, Long domain, String kind, long id, int fromDay, int toDay, double qty) {
        List<UnitRow> out = new ArrayList<>();
        for (int d = fromDay; d <= toDay; d++) {
            out.add(UnitRow.of(String.format("2027-01-%02d", d), product, domain, kind, id, qty, qty));
        }
        return out;
    }

    @Test
    public void vmChurnCountsBothVms() {
        List<UnitRow> rows = days("win.vm.core2", 5L, UnitRow.VM, 1, 1, 10, 8);
        rows.addAll(days("win.vm.core2", 5L, UnitRow.VM, 2, 11, 30, 8));
        Map<Long, PeriodQuantities.Result> r = PeriodQuantities.compute(rows, "any_day", PeriodQuantities.Kind.REPORT, DAYS);
        assertQty(16, q(r, 5));
        assertQty(16, q(r, PeriodQuantities.AUSTIN));
    }

    @Test
    public void hostChurnCountsEachHost() {
        List<UnitRow> rows = days("win.dc.core", null, UnitRow.HOST, 11, 1, 15, 16);
        rows.addAll(days("win.dc.core", null, UnitRow.HOST, 12, 16, 30, 16));
        assertQty(32, q(PeriodQuantities.compute(rows, "any_day", PeriodQuantities.Kind.REPORT, DAYS), PeriodQuantities.AUSTIN));
    }

    @Test
    public void exemptionFromMidPeriodKeepsTheEarlierDays() {
        List<UnitRow> rows = new ArrayList<>();
        for (int d = 1; d <= 30; d++) {
            rows.add(UnitRow.of(String.format("2027-01-%02d", d), "win.vm.core2", 5L, UnitRow.VM, 1, d < 15 ? 8 : 0, d < 15 ? 8 : 0));
        }
        assertQty(8, q(PeriodQuantities.compute(rows, "any_day", PeriodQuantities.Kind.REPORT, DAYS), 5));
    }

    @Test
    public void salPeaksOnDifferentDaysSumToTheCustomerLines() {
        List<UnitRow> rows = new ArrayList<>();
        rows.add(UnitRow.of("2027-01-03", "rds.sal", 1L, UnitRow.SOURCE, 10, 20, 20));
        rows.add(UnitRow.of("2027-01-25", "rds.sal", 1L, UnitRow.SOURCE, 10, 15, 15));
        rows.add(UnitRow.of("2027-01-03", "rds.sal", 2L, UnitRow.SOURCE, 20, 25, 25));
        rows.add(UnitRow.of("2027-01-25", "rds.sal", 2L, UnitRow.SOURCE, 20, 30, 30));
        Map<Long, PeriodQuantities.Result> r = PeriodQuantities.compute(rows, "peak", PeriodQuantities.Kind.REPORT, DAYS);
        assertQty(20, q(r, 1));
        assertQty(30, q(r, 2));
        assertQty(50, q(r, PeriodQuantities.AUSTIN));
    }

    @Test
    public void domainMoveCountsInBothCustomersButOnceInTheTotal() {
        List<UnitRow> rows = days("win.vm.core2", 1L, UnitRow.VM, 7, 1, 11, 8);
        rows.addAll(days("win.vm.core2", 2L, UnitRow.VM, 7, 12, 30, 8));
        Map<Long, PeriodQuantities.Result> r = PeriodQuantities.compute(rows, "any_day", PeriodQuantities.Kind.REPORT, DAYS);
        assertQty(8, q(r, 1));
        assertQty(8, q(r, 2));
        assertQty(8, q(r, PeriodQuantities.AUSTIN));
    }

    @Test
    public void lastDayAndAverage() {
        List<UnitRow> rows = days("sql.std.core", 5L, UnitRow.VM, 1, 1, 15, 4);
        rows.addAll(days("sql.std.core", 5L, UnitRow.VM, 2, 20, 30, 4));
        // VM 2 is still there on the last day
        assertQty(4, q(PeriodQuantities.compute(rows, "last_day", PeriodQuantities.Kind.BILL, DAYS), 5));
        rows.addAll(days("sql.std.core", 5L, UnitRow.VM, 3, 30, 30, 6));
        assertQty(10, q(PeriodQuantities.compute(rows, "last_day", PeriodQuantities.Kind.BILL, DAYS), 5));
        // 15 days x 4 + 11 days x 4 + 1 day x 6 = 110 over 30 days
        assertEquals(0, new BigDecimal("3.6667").compareTo(q(PeriodQuantities.compute(rows, "average", PeriodQuantities.Kind.BILL, DAYS), 5)));
    }

    @Test
    public void exceptionsTravelWithTheQuantity() {
        UnitRow none = new UnitRow(LocalDate.parse("2027-01-05"), "rds.sal", 1, 3L, UnitRow.SOURCE, 0, "no count").exception(Evaluation.NO_COUNT, "domain#3");
        List<UnitRow> rows = new ArrayList<>();
        rows.add(none);
        PeriodQuantities.Result r = PeriodQuantities.compute(rows, "peak", PeriodQuantities.Kind.BILL, DAYS).get(3L);
        assertEquals(1, r.daysNoCount);
        assertEquals("[no_count]", r.exceptionCodes.toString());
    }
}
