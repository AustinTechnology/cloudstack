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
package org.apache.cloudstack.recoverylabs.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.time.Instant;

import org.junit.Test;

/** The calendar month in AWST (UTC+8, no daylight saving) and the 1st 09:00 AWST schedule. */
public class PeriodsTest {
    @Test
    public void aMonthStartsAtMidnightAwstNotUtc() {
        assertEquals(Instant.parse("2026-10-31T16:00:00Z"), Periods.start("2026-11"));
        assertEquals(Instant.parse("2026-11-30T16:00:00Z"), Periods.end("2026-11"));
        assertEquals(Instant.parse("2026-12-31T16:00:00Z"), Periods.end("2026-12"));
        assertEquals("2026-12", Periods.of(Instant.parse("2026-11-30T16:00:00Z")));
        assertEquals("2026-11", Periods.of(Instant.parse("2026-11-30T15:59:59Z")));
        assertEquals("2026-11", Periods.previous(Instant.parse("2026-12-02T01:00:00Z")));
        assertEquals("2025-12", Periods.previous(Instant.parse("2026-01-15T01:00:00Z")));
    }

    @Test
    public void theMonthlyReportIsDueFromNineOnTheFirstForThreeDays() {
        assertNull("00:59:59 AWST on the 1st", Periods.due(Instant.parse("2026-11-30T16:59:59Z")));
        assertEquals("09:00 AWST on the 1st", "2026-11", Periods.due(Instant.parse("2026-12-01T01:00:00Z")));
        assertEquals("2026-11", Periods.due(Instant.parse("2026-12-03T00:00:00Z")));
        assertNull("after the catch-up days", Periods.due(Instant.parse("2026-12-04T01:00:00Z")));
        assertNull(Periods.due(Instant.parse("2026-12-15T01:00:00Z")));
        assertEquals("a new year", "2026-12", Periods.due(Instant.parse("2027-01-01T01:00:00Z")));
        assertEquals("09:00 AWST on the 1st is 01:00 UTC, but 00:30 UTC on the 1st is still the old month", null, Periods.due(Instant.parse("2026-12-01T00:30:00Z")));
    }

    @Test
    public void aBadPeriodIsRefused() {
        for (String bad : new String[] {null, "", "2026", "2026-13", "2026-00", "26-11", "2026-1", "2026-11-01"}) {
            try {
                Periods.parse(bad);
                fail(bad);
            } catch (IllegalArgumentException e) {
                // expected
            }
        }
    }
}
