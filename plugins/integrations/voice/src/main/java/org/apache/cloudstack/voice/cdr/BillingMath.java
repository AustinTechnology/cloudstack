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
package org.apache.cloudstack.voice.cdr;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The arithmetic and wording of the Halo lines (DESIGN 6.9) and the coverage half of period readiness (6.7), with no I/O. */
public final class BillingMath {
    /** The DID meter types, in the order Halo lines are produced. */
    public static final String[] DID_TYPES = {"fnn", "fnn_10", "fnn_100", "13", "1300", "1800", "mobile"};

    private BillingMath() {
    }

    /** Cents, half up: rounding happens once per Halo line. */
    public static BigDecimal cents(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** {@code 412 calls, 31:07:45}, plus {@code ; incl. 3 late calls (0:04:10) from earlier periods} when true-ups are in it. */
    public static String callDescription(long calls, long seconds, long lateCalls, long lateSeconds) {
        StringBuilder sb = new StringBuilder();
        sb.append(calls).append(calls == 1 ? " call, " : " calls, ").append(CdrTime.hms(seconds));
        if (lateCalls > 0) {
            sb.append("; incl. ").append(lateCalls).append(lateCalls == 1 ? " late call (" : " late calls (").append(CdrTime.hms(lateSeconds)).append(") from earlier periods");
        }
        return sb.toString();
    }

    /** The DID price type: a block of 100 or 10 geographic numbers, a single number, or a special kind. */
    public static String didType(String kind, int rangeSize) {
        if (kind != null && (kind.equals("13") || kind.equals("1300") || kind.equals("1800") || kind.equals("mobile"))) {
            return kind;
        }
        return rangeSize >= 100 ? "fnn_100" : rangeSize >= 10 ? "fnn_10" : "fnn";
    }

    /** One Halo DID line: quantity, unit price ex GST (cents) and description. */
    public static final class DidLine {
        public final String type;
        public final BigDecimal quantity;
        public final BigDecimal unitPriceEx;
        public final String description;

        DidLine(String type, BigDecimal quantity, BigDecimal unitPriceEx, String description) {
            this.type = type;
            this.quantity = quantity;
            this.unitPriceEx = unitPriceEx;
            this.description = description;
        }
    }

    /**
     * The line for {@code count} numbers of one type whose unit prices are {@code priceCounts} (price to how many numbers carry it). One price gives
     * quantity and unit price; several (trunks on different offerings) give quantity 1 at the total and "N × type at mixed rates".
     */
    public static DidLine didLine(String type, Map<BigDecimal, Integer> priceCounts) {
        int count = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<BigDecimal, Integer> e : priceCounts.entrySet()) {
            count += e.getValue();
            total = total.add(e.getKey().multiply(BigDecimal.valueOf(e.getValue())));
        }
        if (priceCounts.size() == 1) {
            BigDecimal price = priceCounts.keySet().iterator().next();
            return new DidLine(type, BigDecimal.valueOf(count), cents(price), count + (count == 1 ? " number" : " numbers"));
        }
        return new DidLine(type, BigDecimal.ONE, cents(total), count + " \u00d7 " + type + " at mixed rates");
    }

    // ---------------------------------------------------------------- readiness (DESIGN 6.7 rules 1 and 2)

    /**
     * The reasons the carrier coverage of period [from, to) is not complete. {@code exportFetched} maps a carrier date to the start of the latest
     * successful {@code download_cdrs} that covered it; {@code uninvoicedFetched} is the start of the latest successful uninvoiced fetch. A carrier date
     * is covered when a fetch started at least {@code settle} after the date ended, or after {@code to} for the date that contains {@code to}.
     */
    public static List<String> coverageReasons(Instant from, Instant to, ZoneId carrierZone, java.time.Duration settle, Map<LocalDate, Instant> exportFetched,
            Instant uninvoicedFetched) {
        List<String> reasons = new ArrayList<>();
        LocalDate last = null;
        for (LocalDate d = CdrTime.carrierDate(from, carrierZone); CdrTime.dayStart(d, carrierZone).isBefore(to); d = d.plusDays(1)) {
            Instant end = CdrTime.dayEnd(d, carrierZone);
            if (!end.isAfter(from)) {
                continue;
            }
            Instant needed = (end.isBefore(to) ? end : to).plus(settle);
            Instant got = exportFetched.get(d);
            if (got == null || got.isBefore(needed)) {
                last = d;
            }
        }
        if (last != null) {
            reasons.add("CDR export not complete through " + last);
        }
        if (uninvoicedFetched == null || uninvoicedFetched.isBefore(to.plus(settle))) {
            reasons.add("uninvoiced CDRs not fetched since " + to.plus(settle));
        }
        return reasons;
    }
}
