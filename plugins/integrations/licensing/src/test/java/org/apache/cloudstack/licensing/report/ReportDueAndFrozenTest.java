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
package org.apache.cloudstack.licensing.report;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;

public class ReportDueAndFrozenTest {
    private static Set<String> members(String today, int dueDay, String... pending) {
        return ReportDueAlert.members(LocalDate.parse(today), dueDay, Arrays.asList(pending));
    }

    @Test
    public void notDueBeforeTheDueDayOfTheFollowingMonth() {
        assertTrue(members("2026-12-09", 10, "halo:2026-11").isEmpty());
        assertEquals(new TreeSet<>(Collections.singleton("halo:2026-11 overdue (due 2026-12-10 AWST)")), members("2026-12-10", 10, "halo:2026-11"));
        assertEquals(1, members("2026-12-20", 10, "halo:2026-11").size());
    }

    @Test
    public void lastDayOfTheMonthAddsOneMoreMemberAndTheOverdueOneStays() {
        Set<String> m = members("2026-12-31", 10, "halo:2026-11");
        assertEquals(2, m.size());
        assertTrue(m.contains("halo:2026-11 last day to finalise"));
        // next day the last-day member is gone but the period is still overdue, so the set is not empty (no "Recovered")
        assertEquals(new TreeSet<>(Collections.singleton("halo:2026-11 overdue (due 2026-12-10 AWST)")), members("2027-01-01", 10, "halo:2026-11"));
        // finalised: nothing pending, the set empties and raiseOnSet sends "Recovered"
        assertTrue(members("2027-01-01", 10).isEmpty());
    }

    @Test
    public void aDueDayBeyondTheMonthMeansItsLastDay() {
        assertTrue(members("2027-02-27", 31, "halo:2027-01").isEmpty());
        assertEquals(2, members("2027-02-28", 31, "halo:2027-01").size());
        assertEquals(1, members("2026-12-05", 0, "halo:2026-11").size());
    }

    @Test
    public void severalPendingPeriodsAreSeparateMembers() {
        assertEquals(2, members("2027-01-15", 10, "halo:2026-11", "halo:2026-12").size());
    }

    @Test
    public void periodKeysAndFrozenVersions() {
        assertEquals("halo:2026-12", ReportFrozenPeriods.periodOf(LocalDate.parse("2026-12-31")));
        assertEquals("halo:2027-01", ReportFrozenPeriods.periodOf(LocalDate.parse("2027-01-01")));
        assertEquals(LocalDate.parse("2027-02-28"), ReportFrozenPeriods.lastDayOf("halo:2027-02"));
        assertNull(ReportFrozenPeriods.lastDayOf("other:2027-02"));
        String json = "{\"win.vm.core2\":2,\"rds.sal\":1}";
        assertTrue(ReportFrozenPeriods.usesVersion(json, "win.vm.core2", 2));
        assertFalse(ReportFrozenPeriods.usesVersion(json, "win.vm.core2", 1));
        assertFalse(ReportFrozenPeriods.usesVersion(json, "sql.std.core", 1));
        assertFalse(ReportFrozenPeriods.usesVersion(null, "rds.sal", 1));
        assertFalse(ReportFrozenPeriods.usesVersion("not json", "rds.sal", 1));
    }
}
