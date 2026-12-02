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
package org.apache.cloudstack.unifios.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Row;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.unifios.billing.UsageCalculator.Usage;
import org.junit.Test;

/** The P6 pro-rata table: month edges, grace, retained days, Error status, sizes. Prices are the section 12 launch prices. */
public class UsageCalculatorTest {
    private static final BillingPeriod NOV = new BillingPeriod("halo:2026-11", Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"));
    private static final BillingPeriod DEC = new BillingPeriod("halo:2026-12", Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"));

    private static Usage run(Hist h, BillingPeriod p) {
        return UsageCalculator.compute(p, h.controllers, h.offerings, h.events);
    }

    /** One controller (small, domain 7) with the given events; returns its quantity in the period, or "none". */
    private static String qty(BillingPeriod p, String... typeAt) {
        Hist h = new Hist();
        h.controller(1, "alpha", 7, 1);
        for (int i = 0; i < typeAt.length; i += 2) {
            h.ev(1, typeAt[i], typeAt[i + 1]);
        }
        List<Row> rows = run(h, p).rows;
        return rows.isEmpty() ? "none" : rows.get(0).quantity().toPlainString();
    }

    @Test
    public void wholeMonthIsOne() {
        assertEquals("1.0000", qty(NOV, "CREATED", "2026-10-02T03:04:05Z"));
        assertEquals("1.0000", qty(DEC, "CREATED", "2026-10-02T03:04:05Z"));
    }

    @Test
    public void midMonthCreateIsProRatedPerSecond() {
        assertEquals("0.5000", qty(NOV, "CREATED", "2026-11-16T00:00:00Z"));
        // 12 h into the 30th: 12 h of 720 h
        assertEquals("0.0167", qty(NOV, "CREATED", "2026-11-30T12:00:00Z"));
        // 31-day month
        assertEquals("0.5000", qty(DEC, "CREATED", "2026-12-16T12:00:00Z"));
    }

    @Test
    public void monthEdges() {
        // created at the very end of the period (or later) is not in it
        assertEquals("none", qty(NOV, "CREATED", "2026-12-01T00:00:00Z"));
        assertEquals("none", qty(NOV, "CREATED", "2026-12-15T00:00:00Z"));
        // one second is below the fourth decimal
        assertEquals("none", qty(NOV, "CREATED", "2026-11-30T23:59:59Z"));
        // created in November, running through December: December is a whole month
        assertEquals("1.0000", qty(DEC, "CREATED", "2026-11-20T00:00:00Z"));
        // a delete after the period does not change the period
        assertEquals("1.0000", qty(NOV, "CREATED", "2026-10-01T00:00:00Z", "DELETED", "2026-12-20T00:00:00Z"));
    }

    @Test
    public void billingStopsAtTheDeleteRequest() {
        assertEquals("0.3000", qty(NOV, "CREATED", "2026-10-15T00:00:00Z", "DELETED", "2026-11-10T00:00:00Z"));
        // retained days (7 by default) are not billed: nothing in the month after the delete
        assertEquals("none", qty(DEC, "CREATED", "2026-10-15T00:00:00Z", "DELETED", "2026-11-10T00:00:00Z"));
        assertEquals("none", qty(NOV, "CREATED", "2026-10-15T00:00:00Z", "DELETED", "2026-11-01T00:00:00Z"));
    }

    @Test
    public void restoreStartsBillingAgainAndAPurgeAddsNothing() {
        // 4 days, then retained until the 20th, then 11 days = 15 of 30
        assertEquals("0.5000", qty(NOV, "CREATED", "2026-10-01T00:00:00Z", "DELETED", "2026-11-05T00:00:00Z", "RESTORED", "2026-11-20T00:00:00Z"));
        // the second delete closes the second interval
        assertEquals("0.2000", qty(NOV, "CREATED", "2026-10-01T00:00:00Z", "DELETED", "2026-11-02T00:00:00Z", "RESTORED", "2026-11-10T00:00:00Z", "DELETED", "2026-11-15T00:00:00Z"));
        assertEquals("0.0667", qty(NOV, "CREATED", "2026-10-01T00:00:00Z", "DELETED", "2026-11-03T00:00:00Z", "PURGED", "2026-11-10T00:00:00Z"));
    }

    @Test
    public void graceCoversTwentyFourHoursOfTheFirstInterval() {
        assertEquals("none", qty(NOV, "CREATED", "2026-11-10T12:00:00Z", "DELETED", "2026-11-11T12:00:00Z"));
        assertEquals("none", qty(NOV, "CREATED", "2026-11-10T12:00:00Z", "DELETED", "2026-11-10T12:05:00Z"));
        // one second over: the whole interval is billed, from the create
        assertEquals("0.0333", qty(NOV, "CREATED", "2026-11-10T12:00:00Z", "DELETED", "2026-11-11T12:00:01Z"));
        // a grace controller that straddles the month edge is free in both months
        assertEquals("none", qty(NOV, "CREATED", "2026-10-31T23:00:00Z", "DELETED", "2026-11-01T10:00:00Z"));
        assertEquals("none", qty(DEC, "CREATED", "2026-11-30T23:00:00Z", "DELETED", "2026-12-01T10:00:00Z"));
        assertEquals("none", qty(NOV, "CREATED", "2026-11-30T23:00:00Z", "DELETED", "2026-12-01T10:00:00Z"));
        // grace is for the first interval only: a short second interval after a restore is billed
        assertEquals("0.0333", qty(NOV, "CREATED", "2026-10-01T00:00:00Z", "DELETED", "2026-10-01T10:00:00Z", "RESTORED", "2026-11-10T00:00:00Z", "DELETED", "2026-11-11T00:00:00Z"));
    }

    @Test
    public void errorAndSetupRequiredAreBilled() {
        for (String status : new String[] {"Error", "Setup required", "Degraded"}) {
            Hist h = new Hist();
            h.controller(1, "alpha", 7, 1).status = status;
            h.ev(1, "CREATED", "2026-10-01T00:00:00Z").ev(1, "STATUS_CHANGED", "2026-11-05T00:00:00Z");
            assertEquals(status, "1.0000", run(h, NOV).rows.get(0).quantity().toPlainString());
        }
    }

    @Test
    public void groupsBySizeAndDomainAndSums() {
        Hist h = new Hist();
        h.controller(1, "bravo", 7, 1);
        h.controller(2, "alpha", 7, 1);
        h.controller(3, "charlie", 7, 2);
        h.controller(4, "delta", 8, 3);
        for (int i = 1; i <= 4; i++) {
            h.ev(i, "CREATED", "2026-10-01T00:00:00Z");
        }
        List<Row> rows = run(h, NOV).rows;
        assertEquals(3, rows.size());
        // ordered by domain, then meter key
        Row medium = rows.get(0);
        assertEquals(7, medium.domainId());
        assertEquals("unifios.controller.medium", medium.meterKey());
        assertEquals("30", medium.unitPriceEx().toPlainString());
        Row small = rows.get(1);
        assertEquals("unifios.controller.small", small.meterKey());
        assertEquals("2.0000", small.quantity().toPlainString());
        assertEquals("20", small.unitPriceEx().toPlainString());
        assertEquals("2.0000 controller-months: alpha, bravo", small.description());
        assertEquals(8, rows.get(2).domainId());
        assertEquals("unifios.controller.large", rows.get(2).meterKey());
        assertEquals("40", rows.get(2).unitPriceEx().toPlainString());
    }

    @Test
    public void offeringsWithTheSameMeterButAnotherPriceStayOnSeparateRows() {
        Hist h = new Hist();
        h.offering(4, "Small 2027", "small", "25");
        h.controller(1, "alpha", 7, 1);
        h.controller(2, "bravo", 7, 4);
        h.ev(1, "CREATED", "2026-10-01T00:00:00Z").ev(2, "CREATED", "2026-10-01T00:00:00Z");
        List<Row> rows = run(h, NOV).rows;
        assertEquals(2, rows.size());
        assertEquals("20", rows.get(0).unitPriceEx().toPlainString());
        assertEquals("25", rows.get(1).unitPriceEx().toPlainString());
    }

    @Test
    public void duplicateAndStrayLifecycleEventsAreIgnored() {
        assertEquals("1.0000", qty(NOV, "CREATED", "2026-10-01T00:00:00Z", "CREATED", "2026-11-10T00:00:00Z", "RESTORED", "2026-11-12T00:00:00Z"));
        assertEquals("none", qty(NOV, "DELETED", "2026-10-01T00:00:00Z"));
    }

    @Test
    public void inconsistentHistoryIsAProblemOfThatDomainNotARow() {
        Hist h = new Hist();
        h.controller(1, "orphan", 7, 1);
        h.controller(2, "mystery", 8, 99);
        h.controller(3, "fine", 9, 1);
        h.ev(2, "CREATED", "2026-10-01T00:00:00Z").ev(3, "CREATED", "2026-10-01T00:00:00Z");
        Usage u = run(h, NOV);
        assertEquals(1, u.rows.size());
        assertEquals(9, u.rows.get(0).domainId());
        assertEquals("[controller orphan has no create event]", u.problems.get(7L).toString());
        assertEquals("[controller mystery has an unknown size offering]", u.problems.get(8L).toString());
        assertTrue(!u.problems.containsKey(9L));
    }

    @Test
    public void aControllerCreatedAfterThePeriodIsNotAProblemForIt() {
        Hist h = new Hist();
        h.controller(1, "later", 7, 1).created = Instant.parse("2026-12-05T00:00:00Z");
        assertTrue(run(h, NOV).problems.isEmpty());
    }

    @Test
    public void theSnapshotKeyIsStableAndChangesWithAnyLifecycleEventBeforeTheEnd() {
        Hist h = new Hist();
        h.controller(1, "alpha", 7, 1);
        h.ev(1, "CREATED", "2026-10-01T00:00:00Z");
        String a = run(h, NOV).snapshotKey;
        assertEquals(a, run(h, NOV).snapshotKey);
        assertTrue(!a.equals(run(h, DEC).snapshotKey));
        // an event after the period's end that changes no row cannot change the key
        h.ev(1, "STATUS_CHANGED", "2026-12-20T00:00:00Z");
        assertEquals(a, run(h, NOV).snapshotKey);
        // an event inside it does, even one that changes no row
        h.ev(1, "STATUS_CHANGED", "2026-11-05T00:00:00Z");
        assertTrue(!a.equals(run(h, NOV).snapshotKey));
    }
}
