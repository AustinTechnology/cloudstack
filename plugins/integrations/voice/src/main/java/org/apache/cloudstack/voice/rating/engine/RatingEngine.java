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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.apache.cloudstack.voice.spi.CallToRate;
import org.apache.cloudstack.voice.spi.RatedCall;

/**
 * The pure rating engine (DESIGN 6.4 and 6.5): categorise a call, then charge it by the rate card of the offering in force at its start.
 * No database, no clock and no CloudStack types, so the result is a function of its arguments.
 *
 * <p>Money is {@link BigDecimal} at 6 dp, rounded once per call (HALF_UP); rounding to cents is the Halo line's business.
 * {@code allowance} plans meter seconds per trunk across the batch in start order, so a batch must hold the calls of one billing period;
 * {@link CallToRate#allowanceUsedSeconds} is the usage of that period before the batch.
 */
public final class RatingEngine {
    public static final int SCALE = 6;
    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);
    private static final BigDecimal GST_DIVISOR = new BigDecimal("1.1");

    private RatingEngine() {
    }

    /** OTW's {@code Price} is inc GST; the cost to Austin ex GST is a tenth less. */
    public static BigDecimal costEx(BigDecimal priceInc) {
        return priceInc == null ? BigDecimal.ZERO.setScale(SCALE) : priceInc.divide(GST_DIVISOR, SCALE, RoundingMode.HALF_UP);
    }

    static String dir(CallToRate c) {
        return c.direction != null && c.direction.toLowerCase().startsWith("in") ? "in" : "out";
    }

    /** The category of a call: the built-in exclusion first (DESIGN 6.4 rule 1), then the first enabled rule by priority. {@code rules} must be in priority order. */
    public static String categorise(List<CategoryRule> rules, CallToRate c) {
        boolean unanswered = c.state != null && c.state.equalsIgnoreCase("UNANSWERED");
        if (unanswered || c.durationSeconds <= 0) {
            return Categories.EXCLUDED;
        }
        String d = dir(c);
        for (CategoryRule r : rules) {
            if (r.matches(d, c.rateplan, c.destination, c.source)) {
                return r.category;
            }
        }
        return Categories.UNCATEGORISED;
    }

    /**
     * Rates a batch. {@code cardFor} gives the rate card in force for a call (null: the call has no offering, {@code rate_error=no_offering}).
     * Results come back in the order of {@code calls}.
     */
    public static List<RatedCall> rate(List<CallToRate> calls, List<CategoryRule> rules, Function<CallToRate, RateCard> cardFor) {
        RatedCall[] out = new RatedCall[calls.size()];
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.<Integer, java.time.Instant>comparing(i -> calls.get(i).startUtc, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(i -> calls.get(i).cdrId));
        Map<String, Long> usedSeconds = new HashMap<>();
        for (int i : order) {
            CallToRate c = calls.get(i);
            RatedCall r = new RatedCall();
            r.cdrId = c.cdrId;
            r.category = categorise(rules, c);
            out[i] = r;
            if (Categories.EXCLUDED.equals(r.category) || Categories.EMERGENCY.equals(r.category)) {
                r.chargeEx = zero();
                continue;
            }
            if (Categories.UNCATEGORISED.equals(r.category)) {
                r.rateError = "uncategorised";
                continue;
            }
            RateCard card = cardFor.apply(c);
            if (card == null) {
                r.rateError = "no_offering";
                continue;
            }
            r.offeringId = card.id;
            RateRow row = card.rates.get(r.category);
            if (row == null || (row.markup && row.markupMultiplier == null)) {
                r.rateError = "no_rate";
                continue;
            }
            int covered = 0;
            boolean planned = !"in".equals(dir(c)) && !RateCard.PAYG.equals(card.planType) && card.planCategories.contains(r.category);
            if (planned && RateCard.UNLIMITED.equals(card.planType)) {
                covered = c.durationSeconds;
            } else if (planned && RateCard.ALLOWANCE.equals(card.planType)) {
                String key = c.trunkId != null ? "t" + c.trunkId : "d" + c.domainId;
                long used = usedSeconds.computeIfAbsent(key, k -> c.allowanceUsedSeconds == null ? 0L : c.allowanceUsedSeconds.longValue());
                long left = Math.max(0L, (card.allowanceMinutes == null ? 0L : card.allowanceMinutes.longValue()) * 60L - used);
                covered = (int) Math.min(c.durationSeconds, left);
                usedSeconds.put(key, used + covered);
            }
            r.planSeconds = covered;
            r.chargeEx = charge(row, c, c.durationSeconds - covered);
        }
        List<RatedCall> list = new ArrayList<>(out.length);
        for (RatedCall r : out) {
            list.add(r);
        }
        return list;
    }

    /** The charge for {@code chargedSeconds} of a call: whole call when it equals the duration, a pro rata share otherwise. */
    static BigDecimal charge(RateRow row, CallToRate c, int chargedSeconds) {
        if (chargedSeconds <= 0) {
            return zero();
        }
        BigDecimal secs = BigDecimal.valueOf(chargedSeconds);
        if (row.markup) {
            BigDecimal marked = (c.costEx == null ? BigDecimal.ZERO : c.costEx).multiply(row.markupMultiplier);
            if (chargedSeconds == c.durationSeconds) {
                return marked.setScale(SCALE, RoundingMode.HALF_UP);
            }
            return marked.multiply(secs).divide(BigDecimal.valueOf(c.durationSeconds), SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal perMin = "in".equals(dir(c)) ? row.inboundPerMinEx : row.outboundPerMinEx;
        return row.flagfallEx.add(secs.multiply(perMin).divide(SIXTY, 12, RoundingMode.HALF_UP)).setScale(SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(SCALE);
    }
}
