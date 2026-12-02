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
package org.apache.cloudstack.licensing.windows;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** The end, withdraw and slot-in rules shared by class overrides and host profiles. */
public class DatedRowsTest {
    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static DatedRows.Span span(long id, String from, String to) {
        return new DatedRows.Span(id, d(from), to == null ? null : d(to));
    }

    @Test
    public void firstRowIsJustInserted() {
        DatedRows.Plan p = DatedRows.planSet(Collections.<DatedRows.Span>emptyList(), d("2027-01-10"), null);
        assertEquals(0, p.touched());
        assertNull(p.newTo);
    }

    @Test
    public void aNewRowEndsTheCoveringRowAtItsStart() {
        List<DatedRows.Span> rows = Arrays.asList(span(1, "2027-01-01", null));
        DatedRows.Plan p = DatedRows.planSet(rows, d("2027-01-10"), null);
        assertEquals(d("2027-01-10"), p.endAt.get(1L));
        assertTrue(p.withdraw.isEmpty());
    }

    @Test
    public void aRowStartingOnTheSameDayIsReplaced() {
        List<DatedRows.Span> rows = Arrays.asList(span(1, "2027-01-01", "2027-01-10"), span(2, "2027-01-10", null));
        DatedRows.Plan p = DatedRows.planSet(rows, d("2027-01-10"), null);
        assertEquals(Arrays.asList(2L), p.withdraw);
        assertTrue(p.endAt.isEmpty());
    }

    @Test
    public void aNewRowSlotsInBeforeALaterOne() {
        List<DatedRows.Span> rows = Arrays.asList(span(1, "2027-01-01", "2027-02-01"), span(2, "2027-02-01", null));
        DatedRows.Plan open = DatedRows.planSet(rows, d("2027-01-10"), null);
        assertEquals(d("2027-02-01"), open.newTo);
        assertEquals(d("2027-01-10"), open.endAt.get(1L));
        DatedRows.Plan shorter = DatedRows.planSet(rows, d("2027-01-10"), d("2027-01-20"));
        assertEquals(d("2027-01-20"), shorter.newTo);
    }

    @Test
    public void clearEndsTheCoveringRowAndWithdrawsLaterOnes() {
        List<DatedRows.Span> rows = Arrays.asList(span(1, "2027-01-01", "2027-02-01"), span(2, "2027-02-01", null), span(3, "2026-12-01", "2026-12-20"));
        DatedRows.Plan p = DatedRows.planClear(rows, d("2027-01-10"));
        assertEquals(d("2027-01-10"), p.endAt.get(1L));
        assertEquals(Arrays.asList(2L), p.withdraw);
        assertEquals(2, p.touched());
        assertEquals(0, DatedRows.planClear(Arrays.asList(span(3, "2026-12-01", "2026-12-20")), d("2027-01-10")).touched());
    }

    @Test
    public void validToIsExclusive() {
        assertTrue(span(1, "2027-01-01", "2027-01-10").covers(d("2027-01-09")));
        assertTrue(!span(1, "2027-01-01", "2027-01-10").covers(d("2027-01-10")));
    }
}
