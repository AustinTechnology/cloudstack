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
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import org.junit.Test;

public class RetentionTest {
    private static final ZoneId PERTH = ZoneId.of("Australia/Perth");

    private static Retention.Item at(int d, int h) {
        Instant t = ZonedDateTime.of(2026, 11, d, h, 0, 0, 0, PERTH).toInstant();
        return new Retention.Item(SnapshotSchedule.token(t), t);
    }

    /** Four working weeks of the default schedule: Mon 2 Nov to Fri 27 Nov, 07:00, 12:00 and 17:00. */
    private static List<Retention.Item> fourWeeks() {
        List<Retention.Item> all = new ArrayList<>();
        for (int d = 2; d <= 27; d++) {
            int dow = ZonedDateTime.of(2026, 11, d, 0, 0, 0, 0, PERTH).getDayOfWeek().getValue();
            if (dow <= 5) {
                all.add(at(d, 7));
                all.add(at(d, 12));
                all.add(at(d, 17));
            }
        }
        return all;
    }

    private static List<String> kept(List<Retention.Item> all, List<String> deleted) {
        List<String> out = new ArrayList<>();
        for (Retention.Item i : all) {
            if (!deleted.contains(i.token)) {
                out.add(i.token);
            }
        }
        return out;
    }

    @Test
    public void theDefaultPolicyKeepsFifteenPlusTheLastOfEachOfThreeEarlierWeeks() {
        List<Retention.Item> all = fourWeeks();
        List<String> keptTokens = kept(all, Retention.toDelete(all, SnapshotPolicy.defaults(), 60));
        // 15 newest = Fri 27 17:00 back to Mon 23 07:00; weekly = Fri 27 17:00 (already kept), Fri 20, Fri 13, Fri 6 at 17:00 (4 weeks)
        assertEquals(15 + 3, keptTokens.size());
        assertTrue(keptTokens.contains(at(27, 17).token));
        assertTrue(keptTokens.contains(at(23, 7).token));
        assertTrue(keptTokens.contains(at(20, 17).token));
        assertTrue(keptTokens.contains(at(13, 17).token));
        assertTrue(keptTokens.contains(at(6, 17).token));
        assertTrue(!keptTokens.contains(at(19, 17).token));
        assertTrue(!keptTokens.contains(at(2, 17).token));
    }

    @Test
    public void deletionsComeOldestFirst() {
        List<String> del = Retention.toDelete(fourWeeks(), SnapshotPolicy.defaults(), 60);
        assertEquals(at(2, 7).token, del.get(0));
    }

    @Test
    public void dailyKeepsTheLastSnapshotOfTheNewestDays() {
        SnapshotPolicy p = new SnapshotPolicy(SnapshotPolicy.HOURLY, List.of(7, 12, 17), EnumSet.allOf(java.time.DayOfWeek.class), "Australia/Perth", 1, 3, 0, true);
        List<Retention.Item> all = fourWeeks();
        List<String> keptTokens = kept(all, Retention.toDelete(all, p, 60));
        assertEquals(3, keptTokens.size());
        assertTrue(keptTokens.contains(at(27, 17).token));
        assertTrue(keptTokens.contains(at(26, 17).token));
        assertTrue(keptTokens.contains(at(25, 17).token));
    }

    @Test
    public void nothingIsDeletedWhileTheKeepCountsCoverEverything() {
        List<Retention.Item> few = List.of(at(2, 7), at(2, 12));
        assertTrue(Retention.toDelete(few, SnapshotPolicy.defaults(), 60).isEmpty());
        assertTrue(Retention.toDelete(new ArrayList<>(), SnapshotPolicy.defaults(), 60).isEmpty());
    }

    @Test
    public void aLoweredLimitDropsTheOldestKeptOnes() {
        List<Retention.Item> all = fourWeeks();
        List<String> keptTokens = kept(all, Retention.toDelete(all, SnapshotPolicy.defaults(), 5));
        assertEquals(5, keptTokens.size());
        assertTrue(keptTokens.contains(at(27, 17).token));
        assertTrue(!keptTokens.contains(at(6, 17).token));
    }

    @Test
    public void theSixtyFourLimitOfWindowsAlwaysApplies() {
        List<Retention.Item> many = new ArrayList<>();
        for (int d = 1; d <= 28; d++) {
            for (int h = 0; h < 24; h += 6) {
                many.add(at(d, h));
            }
        }
        SnapshotPolicy p = new SnapshotPolicy(SnapshotPolicy.HOURLY, List.of(0), EnumSet.allOf(java.time.DayOfWeek.class), "Australia/Perth", 100, 0, 0, true);
        assertEquals(64, kept(many, Retention.toDelete(many, p, 1000)).size());
    }
}
