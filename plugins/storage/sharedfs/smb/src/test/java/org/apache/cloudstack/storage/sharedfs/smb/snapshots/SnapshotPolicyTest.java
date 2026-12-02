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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.DayOfWeek;
import java.util.List;

import org.junit.Test;

public class SnapshotPolicyTest {
    private static SnapshotPolicy merge(String schedule, String hours, String days, String tz, Integer kh, Integer kd, Integer kw) {
        return SnapshotPolicy.merge(SnapshotPolicy.defaults(), schedule, hours, days, tz, kh, kd, kw, 60);
    }

    @Test
    public void theDefaultIsWeekdaysAtSevenTwelveAndFiveAwstKeepingFifteenPlusFourWeekly() {
        SnapshotPolicy d = SnapshotPolicy.defaults();
        assertEquals("hourly", d.schedule);
        assertEquals("7,12,17", d.hoursCsv());
        assertEquals("MON,TUE,WED,THU,FRI", d.daysCsv());
        assertEquals("Australia/Perth", d.timezone);
        assertEquals(15, d.keepHourly);
        assertEquals(4, d.keepWeekly);
        assertFalse(d.stored);
    }

    @Test
    public void aLeftOutParameterKeepsItsValue() {
        SnapshotPolicy p = merge(null, null, null, null, 10, null, null);
        assertEquals(10, p.keepHourly);
        assertEquals("7,12,17", p.hoursCsv());
        assertTrue(p.stored);
    }

    @Test
    public void hoursAndDaysAreParsedAndDeduplicated() {
        SnapshotPolicy p = merge(null, "17, 7,7,12", "mon,Wednesday,FRI", null, null, null, null);
        assertEquals("7,12,17", p.hoursCsv());
        assertEquals(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), List.copyOf(p.days));
    }

    @Test
    public void switchingToDailyWithoutHoursPicksTwoInTheMorning() {
        assertEquals("2", merge("daily", null, null, null, null, null, null).hoursCsv());
    }

    @Test
    public void whatCannotWorkIsRefusedWithAReadableMessage() {
        assertThrows(IllegalArgumentException.class, () -> merge("weekly", null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, "24", null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, "x", null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, "", null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge("daily", "7,12", null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, null, "FUNDAY", null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, null, null, "Mars/Olympus", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, null, null, null, -1, null, null));
        assertThrows(IllegalArgumentException.class, () -> merge(null, null, null, null, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> merge(null, null, null, null, 40, 20, 10));
        assertThrows(IllegalArgumentException.class, () -> SnapshotPolicy.merge(SnapshotPolicy.defaults(), null, null, null, null, 30, 0, 0, 20));
    }

    @Test
    public void theSixtyFourLimitHoldsEvenWhenTheDomainAllowsMore() {
        assertThrows(IllegalArgumentException.class, () -> SnapshotPolicy.merge(SnapshotPolicy.defaults(), null, null, null, null, 60, 5, 0, 1000));
        assertEquals(64, SnapshotPolicy.merge(SnapshotPolicy.defaults(), null, null, null, null, 60, 4, 0, 1000).totalKept());
    }

    @Test
    public void offNeedsNoHoursOrRetention() {
        SnapshotPolicy off = merge("off", "", null, null, 0, 0, 0);
        assertTrue(off.isOff());
    }
}
