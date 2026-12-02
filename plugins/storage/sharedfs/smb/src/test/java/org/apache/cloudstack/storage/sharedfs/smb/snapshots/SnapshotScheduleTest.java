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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;

import org.junit.Test;

public class SnapshotScheduleTest {
    private static final ZoneId PERTH = ZoneId.of("Australia/Perth");

    private static Instant perth(int y, int m, int d, int h, int min) {
        return ZonedDateTime.of(y, m, d, h, min, 0, 0, PERTH).toInstant();
    }

    // 2 Dec 2026 is a Wednesday, 5 Dec a Saturday, 7 Dec a Monday.

    @Test
    public void theDefaultPolicyHasItsLatestSlotAtTheLastPassedHourOfTheDay() {
        SnapshotPolicy p = SnapshotPolicy.defaults();
        assertEquals(perth(2026, 12, 2, 12, 0), SnapshotSchedule.latestSlot(p, perth(2026, 12, 2, 12, 0)));
        assertEquals(perth(2026, 12, 2, 12, 0), SnapshotSchedule.latestSlot(p, perth(2026, 12, 2, 16, 59)));
        assertEquals(perth(2026, 12, 2, 17, 0), SnapshotSchedule.latestSlot(p, perth(2026, 12, 2, 23, 0)));
    }

    @Test
    public void beforeTheFirstHourTheLatestSlotIsYesterdaysLastOne() {
        assertEquals(perth(2026, 12, 1, 17, 0), SnapshotSchedule.latestSlot(SnapshotPolicy.defaults(), perth(2026, 12, 2, 6, 59)));
    }

    @Test
    public void weekendsAreSkippedSoMondayMorningLooksBackToFriday() {
        SnapshotPolicy p = SnapshotPolicy.defaults();
        assertEquals(perth(2026, 12, 4, 17, 0), SnapshotSchedule.latestSlot(p, perth(2026, 12, 6, 12, 0)));
        assertEquals(perth(2026, 12, 4, 17, 0), SnapshotSchedule.latestSlot(p, perth(2026, 12, 7, 6, 0)));
        assertEquals(perth(2026, 12, 7, 7, 0), SnapshotSchedule.nextSlot(p, perth(2026, 12, 5, 9, 0)));
        assertEquals(perth(2026, 12, 2, 17, 0), SnapshotSchedule.nextSlot(p, perth(2026, 12, 2, 12, 0)));
    }

    @Test
    public void anOffPolicyHasNoSlot() {
        SnapshotPolicy off = SnapshotPolicy.merge(SnapshotPolicy.defaults(), "off", null, null, null, null, null, null, 60);
        assertNull(SnapshotSchedule.latestSlot(off, Instant.now()));
        assertNull(SnapshotSchedule.nextSlot(off, Instant.now()));
        assertFalse(SnapshotSchedule.due(off, Instant.now(), null, null));
    }

    @Test
    public void dueMeansASlotThatIsAfterTheServerAndAfterTheLastAttempt() {
        SnapshotPolicy p = SnapshotPolicy.defaults();
        Instant now = perth(2026, 12, 2, 12, 5);
        Instant slot = perth(2026, 12, 2, 12, 0);
        assertTrue(SnapshotSchedule.due(p, now, null, perth(2026, 12, 1, 9, 0)));
        assertTrue(SnapshotSchedule.due(p, now, perth(2026, 12, 2, 7, 0), perth(2026, 12, 1, 9, 0)));
        assertFalse("already attempted for this slot, even when it failed", SnapshotSchedule.due(p, now, slot.plusSeconds(3), perth(2026, 12, 1, 9, 0)));
        assertFalse("a server created after the slot does not get a snapshot for it", SnapshotSchedule.due(p, now, null, perth(2026, 12, 2, 12, 3)));
        assertTrue(SnapshotSchedule.due(p, perth(2026, 12, 2, 17, 0), slot.plusSeconds(3), perth(2026, 12, 1, 9, 0)));
    }

    @Test
    public void aMissedSlotIsTakenOnceAfterADowntime() {
        SnapshotPolicy p = SnapshotPolicy.defaults();
        Instant lastAttempt = perth(2026, 12, 1, 17, 0);
        Instant now = perth(2026, 12, 3, 9, 0);
        assertTrue(SnapshotSchedule.due(p, now, lastAttempt, perth(2026, 11, 1, 9, 0)));
        assertEquals(perth(2026, 12, 3, 7, 0), SnapshotSchedule.latestSlot(p, now));
        assertFalse(SnapshotSchedule.due(p, now, perth(2026, 12, 3, 9, 0), perth(2026, 11, 1, 9, 0)));
    }

    @Test
    public void aDailyPolicyHasOneSlotAndFollowsTheZoneAcrossDaylightSaving() {
        SnapshotPolicy daily = new SnapshotPolicy(SnapshotPolicy.DAILY, List.of(2), EnumSet.allOf(java.time.DayOfWeek.class), "Australia/Sydney", 7, 0, 0, true);
        ZoneId sydney = ZoneId.of("Australia/Sydney");
        Instant summer = ZonedDateTime.of(2026, 12, 2, 2, 0, 0, 0, sydney).toInstant();
        Instant winter = ZonedDateTime.of(2026, 6, 2, 2, 0, 0, 0, sydney).toInstant();
        assertEquals(summer, SnapshotSchedule.latestSlot(daily, summer.plusSeconds(60)));
        assertEquals(winter, SnapshotSchedule.latestSlot(daily, winter.plusSeconds(60)));
        assertEquals("02:00 Sydney is one hour earlier in UTC in summer than in winter", 3600, Math.floorMod(winter.getEpochSecond() - summer.getEpochSecond(), 86400));
    }

    @Test
    public void tokensAreGmtAndRoundTrip() {
        Instant t = Instant.parse("2026-12-02T03:04:05Z");
        assertEquals("@GMT-2026.12.02-03.04.05", SnapshotSchedule.token(t));
        assertEquals(t, SnapshotSchedule.parseToken("@GMT-2026.12.02-03.04.05"));
        assertNull(SnapshotSchedule.parseToken("2026.12.02"));
        assertNull(SnapshotSchedule.parseToken("@GMT-nonsense"));
    }

    @Test
    public void weeksStartOnMondayInThePolicyZone() {
        Instant sundayNightPerth = perth(2026, 12, 6, 23, 30);
        Instant mondayMorningPerth = perth(2026, 12, 7, 0, 30);
        assertTrue(SnapshotSchedule.weekKey(mondayMorningPerth, PERTH) > SnapshotSchedule.weekKey(sundayNightPerth, PERTH));
        assertEquals(SnapshotSchedule.weekKey(perth(2026, 12, 2, 7, 0), PERTH), SnapshotSchedule.weekKey(perth(2026, 12, 4, 17, 0), PERTH));
    }
}
