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
package org.apache.cloudstack.voice.rating.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.spi.CallToRate;
import org.apache.cloudstack.voice.spi.RatedCall;
import org.junit.Test;

public class RatingEngineTest {
    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static CallToRate call(long id, int minutesAfterStart, String dir, String rateplan, String destination, String source, int seconds, String costEx) {
        CallToRate c = new CallToRate();
        c.cdrId = id;
        c.startUtc = T0.plusSeconds(minutesAfterStart * 60L);
        c.direction = dir;
        c.rateplan = rateplan;
        c.destination = destination;
        c.source = source;
        c.durationSeconds = seconds;
        c.state = "ANSWERED";
        c.costEx = d(costEx);
        c.trunkId = 1L;
        return c;
    }

    private static RateCard card(String plan, Integer allowance, String planCats, RateRow... rows) {
        Map<String, RateRow> m = new LinkedHashMap<>();
        for (RateRow r : rows) {
            m.put(r.category, r);
        }
        return new RateCard(7, "test", plan, new LinkedHashSet<>(Arrays.asList(planCats.split(","))), allowance, m);
    }

    private static List<RatedCall> rate(RateCard card, CallToRate... calls) {
        return RatingEngine.rate(Arrays.asList(calls), SeedFixtures.rules(), c -> card);
    }

    @Test
    public void perSecondPricedPerMinuteOnTheLaunchPaygCard() {
        RateCard payg = SeedFixtures.card(1, "PAYG");
        List<RatedCall> r = RatingEngine.rate(Arrays.asList(
                call(1, 0, "outbound", "Mobile", "61407721517", "61882000550", 46, "0.014545"),
                call(2, 1, "outbound", "Mobile", "61427824393", "61882000550", 3, "0.010000"),
                call(3, 2, "outbound", "National", "61883811644", "61882000550", 141, "0.033636")), SeedFixtures.rules(), c -> payg);
        assertEquals("mobile", r.get(0).category);
        assertEquals(d("0.053667"), r.get(0).chargeEx);    // 46 s x 0.07 / 60 = 0.0536666..
        assertEquals(d("0.003500"), r.get(1).chargeEx);    // 3 s: no 1 minute minimum, no per-call rounding
        assertEquals(d("0.164500"), r.get(2).chargeEx);    // 141 s x 0.07 / 60
        assertEquals(1L, (long) r.get(0).offeringId);
    }

    @Test
    public void flagfallOnAnsweredCallsOnlyAndUnansweredIsExcluded() {
        RateCard c = card("payg", null, "national", RateRow.rate("national", "0.25", "0", "0.12"));
        CallToRate answered = call(1, 0, "outbound", "National", "61883811644", "6188", 60, "0.05");
        CallToRate unanswered = call(2, 1, "outbound", "National", "61883811644", "6188", 30, "0.05");
        unanswered.state = "UNANSWERED";
        CallToRate zero = call(3, 2, "outbound", "National", "61883811644", "6188", 0, "0.00");
        List<RatedCall> r = rate(c, answered, unanswered, zero);
        assertEquals(d("0.370000"), r.get(0).chargeEx);    // 0.25 + 60 s x 0.12 / 60
        assertEquals("excluded", r.get(1).category);
        assertEquals(d("0.000000"), r.get(1).chargeEx);
        assertEquals("excluded", r.get(2).category);
        assertNull(r.get(1).rateError);
    }

    @Test
    public void markupIsCostExTimesMultiplierAndPassesTheMinimumThrough() {
        RateCard payg = SeedFixtures.card(1, "PAYG");
        List<RatedCall> r = RatingEngine.rate(Arrays.asList(
                call(1, 0, "outbound", "Kosovo Mobile", "38343704392", "61882000550", 1043, "33.509091"),
                call(2, 1, "outbound", "United Kingdom", "442071234567", "61882000550", 1, "0.010000"),
                call(3, 2, "outbound", "1800 Number", "611800011983", "61882000550", 233, "0")), SeedFixtures.rules(), c -> payg);
        assertEquals("international", r.get(0).category);
        assertEquals(d("67.018182"), r.get(0).chargeEx);
        assertEquals(d("0.020000"), r.get(1).chargeEx);    // OTW's 1 s minimum of $0.011 inc GST (0.01 ex) passes through at x2
        assertEquals("1800", r.get(2).category);
        assertEquals(d("0.000000"), r.get(2).chargeEx);    // 1800 out is free on PAYG
    }

    @Test
    public void unlimitedZeroesFlagfallAndRecordsPlanSecondsButChargesInboundAndOtherCategories() {
        RateCard c = card("unlimited", null, "national,mobile",
                RateRow.rate("national", "0.25", "0", "0.12"), RateRow.rate("1300", "0.10", "0.07", "0.07"), RateRow.markup("international", "2.0"),
                RateRow.rate("mobile", "0", "0", "0.10"));
        List<RatedCall> r = rate(c,
                call(1, 0, "outbound", "National", "61883811644", "6188", 141, "0.05"),
                call(2, 1, "inbound", "", "6188", "61883811644", 120, "0"),
                call(3, 2, "inbound", "1300 Inbound", "611300377151", "61883811644", 168, "0.056"),
                call(4, 3, "outbound", "Albania", "355421234567", "6188", 60, "0.50"));
        assertEquals(d("0.000000"), r.get(0).chargeEx);    // flagfall included in "unlimited"
        assertEquals(141, r.get(0).planSeconds);
        assertEquals(d("0.250000"), r.get(1).chargeEx);    // inbound is never plan-covered: card rates, and the flagfall of an answered call (the launch cards have none)
        assertEquals(0, r.get(1).planSeconds);
        assertEquals(d("0.296000"), r.get(2).chargeEx);    // 0.10 flagfall + 168 s x 0.07 / 60: inbound is charged at the card
        assertEquals(d("1.000000"), r.get(3).chargeEx);    // international is never in the plan: markup on 0.50
        assertEquals(0, r.get(3).planSeconds);
    }

    @Test
    public void allowanceIsSplitAcrossTheBoundaryAndOverageIsChargedAtTheCardRates() {
        // 10 minutes = 600 s per trunk per period, pooled across the plan categories
        RateCard c = card("allowance", 10, "national,mobile", RateRow.rate("national", "0.10", "0", "0.12"), RateRow.rate("mobile", "0.10", "0", "0.30"));
        List<RatedCall> r = rate(c,
                call(3, 20, "outbound", "National", "61883811644", "6188", 60, "0.05"),   // given out of order: start order decides
                call(1, 0, "outbound", "National", "61883811644", "6188", 400, "0.05"),
                call(2, 10, "outbound", "Mobile", "61407721517", "6188", 300, "0.05"));
        assertEquals(400, r.get(1).planSeconds);
        assertEquals(d("0.000000"), r.get(1).chargeEx);
        assertEquals(200, r.get(2).planSeconds);          // 200 s of the 300 s call are covered
        assertEquals(d("0.600000"), r.get(2).chargeEx);   // rest: 0.10 flagfall + 100 s x 0.30 / 60
        assertEquals(0, r.get(0).planSeconds);
        assertEquals(d("0.220000"), r.get(0).chargeEx);   // after the allowance: normal rates, flagfall included
    }

    @Test
    public void allowanceStartsFromTheSecondsAlreadyUsedAndInboundDoesNotConsumeIt() {
        RateCard c = card("allowance", 10, "national", RateRow.rate("national", "0", "0.05", "0.12"));
        CallToRate first = call(1, 0, "outbound", "National", "61883811644", "6188", 300, "0.05");
        first.allowanceUsedSeconds = 500;
        CallToRate inbound = call(2, 1, "inbound", "", "6188", "61883811644", 300, "0");
        List<RatedCall> r = rate(c, first, inbound);
        assertEquals(100, r.get(0).planSeconds);
        assertEquals(d("0.400000"), r.get(0).chargeEx);   // 200 s over x 0.12 / 60
        assertEquals(0, r.get(1).planSeconds);
    }

    @Test
    public void allowanceSplitOfAMarkedUpCallChargesItsShareOfTheMarkedUpCost() {
        RateCard c = card("allowance", 5, "international", RateRow.markup("international", "2.0"));
        // 300 s allowance: a 600 s call at cost 3.00 -> 300 s covered, half of 6.00 charged
        // (international in a plan is unusual but legal: it is the admin's category list)
        List<RatedCall> r = rate(c, call(1, 0, "outbound", "Albania", "355421234567", "6188", 600, "3.00"));
        assertEquals(300, r.get(0).planSeconds);
        assertEquals(d("3.000000"), r.get(0).chargeEx);
    }

    @Test
    public void allowanceCarriesAcrossAnOfferingChangeUsingTheNewAllowance() {
        RateCard small = card("allowance", 5, "national", RateRow.rate("national", "0", "0", "0.60"));
        RateCard big = new RateCard(8, "big", "allowance", Collections.singleton("national"), 10, small.rates);
        CallToRate a = call(1, 0, "outbound", "National", "61883811644", "6188", 300, "0.05");
        CallToRate b = call(2, 10, "outbound", "National", "61883811644", "6188", 400, "0.05");
        List<RatedCall> r = RatingEngine.rate(Arrays.asList(a, b), SeedFixtures.rules(), c -> c.cdrId == 1 ? small : big);
        assertEquals(300, r.get(0).planSeconds);
        assertEquals(300, r.get(1).planSeconds);          // new allowance 600 s minus the 300 s used this period
        assertEquals(d("1.000000"), r.get(1).chargeEx);   // 100 s x 0.60 / 60
    }

    @Test
    public void errorsAreNamedAndNeverGuessed() {
        RateCard c = card("payg", null, "national", RateRow.rate("national", "0", "0", "0.12"));
        CallToRate unknown = call(1, 0, "outbound", "Premium 19xx", "611900123456", "6188", 60, "0.5");
        CallToRate noRate = call(2, 1, "outbound", "Mobile", "61407721517", "6188", 60, "0.5");
        CallToRate noOffering = call(3, 2, "outbound", "National", "61883811644", "6188", 60, "0.5");
        List<RatedCall> r = RatingEngine.rate(Arrays.asList(unknown, noRate, noOffering), SeedFixtures.rules(), x -> x.cdrId == 3 ? null : c);
        assertEquals("uncategorised", r.get(0).category);
        assertEquals("uncategorised", r.get(0).rateError);
        assertNull(r.get(0).chargeEx);
        assertEquals("no_rate", r.get(1).rateError);
        assertEquals("no_offering", r.get(2).rateError);
    }

    @Test
    public void emergencyNumbersAreNeverCharged() {
        RateCard payg = SeedFixtures.card(1, "PAYG");
        List<RatedCall> r = RatingEngine.rate(Arrays.asList(call(1, 0, "outbound", "National", "61000", "6188", 90, "0.1")), SeedFixtures.rules(), c -> payg);
        assertEquals("emergency", r.get(0).category);
        assertEquals(d("0.000000"), r.get(0).chargeEx);
    }

    @Test
    public void categorisationFollowsTheSeededRules() {
        List<CategoryRule> rules = SeedFixtures.rules();
        String[][] cases = {
            // direction, rateplan, destination, source, expected
            {"outbound", "13/1300 Number", "611300902500", "6188", "1300"},
            {"outbound", "13/1300 Number", "61137212", "6188", "13"},
            {"outbound", "1800 Number", "611800011983", "6188", "1800"},
            {"outbound", "Singapore Mobile", "6591234567", "6188", "international"},
            {"inbound", "1300 Inbound", "611300377151", "61883811644", "1300"},
            {"inbound", "1300 Inbound", "61131313", "61883811644", "13"},
            {"inbound", "1800 Inbound (nat)", "611800156954", "61883811644", "1800"},
            {"inbound", "", "61882000550", "61407721517", "mobile"},
            {"inbound", "", "61882000550", "61731234567", "national"},
            {"inbound", "", "61882000550", "6421234567", "international"},
            {"inbound", "", "61882000550", "Blocked", "national"},
            {"inbound", "", "61882000550", "13", "national"},
            {"outbound", "Directory", "611234", "6188", "operator"},
        };
        for (String[] k : cases) {
            CallToRate c = call(1, 0, k[0], k[1], k[2], k[3], 30, "0.01");
            assertEquals(Arrays.toString(k), k[4], RatingEngine.categorise(rules, c));
        }
    }

    @Test
    public void emptyBatch() {
        assertEquals(new ArrayList<RatedCall>(), RatingEngine.rate(new ArrayList<CallToRate>(), SeedFixtures.rules(), c -> null));
    }
}
