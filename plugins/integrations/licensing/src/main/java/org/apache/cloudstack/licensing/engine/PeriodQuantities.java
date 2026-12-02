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
package org.apache.cloudstack.licensing.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.cloudstack.licensing.catalogue.Product;

/**
 * The only code that turns daily unit rows into a period quantity (DESIGN 7.4). The report lane, the billing lane, {@code listSplaUsage period=} and
 * the parity script all call it, so they never disagree. It works on {@code spla_unit_day} rows, never on domain totals.
 *
 * <p>Customer level (one domain): {@code any_day} = each unit's highest day, summed; {@code last_day} = each unit's value on the period's last day, summed;
 * {@code peak} = the highest daily sum of the domain's units; {@code average} = the sum of daily sums over the days in the period. Austin level: the same
 * rules with units keyed by unit only (a VM that moved domain counts once), except {@code peak}, which is the sum of each domain's own peak so a SAL total
 * equals the sum of the customer lines.
 */
public final class PeriodQuantities {
    /** The key of the Austin-level group in the per-domain map (domain ids start at 1). */
    public static final long AUSTIN = 0L;

    public enum Kind { REPORT, BILL }

    /** A quantity with what the evaluator said about the rows behind it. */
    public static final class Result {
        public final BigDecimal quantity;
        public final int units;
        public final Set<String> exceptionCodes;
        /** Days in the period that had at least one row, and days whose rows all said "no count". */
        public final int daysWithRows;
        public final int daysNoCount;

        Result(BigDecimal quantity, int units, Set<String> exceptionCodes, int daysWithRows, int daysNoCount) {
            this.quantity = quantity;
            this.units = units;
            this.exceptionCodes = exceptionCodes;
            this.daysWithRows = daysWithRows;
            this.daysNoCount = daysNoCount;
        }
    }

    private PeriodQuantities() {
    }

    /** The GMT days of a period {@code [from, to)} given as dates, {@code to} exclusive. */
    public static List<LocalDate> days(LocalDate from, LocalDate toExclusive) {
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = from; d.isBefore(toExclusive); d = d.plusDays(1)) {
            out.add(d);
        }
        return out;
    }

    /** Quantity per domain id of one product, plus {@link #AUSTIN} for the Austin-level total. Rows of other products must not be passed. */
    public static Map<Long, Result> compute(Collection<UnitRow> rows, String basis, Kind kind, List<LocalDate> days) {
        Map<Long, List<UnitRow>> byDomain = new LinkedHashMap<>();
        for (UnitRow r : rows) {
            byDomain.computeIfAbsent(r.domainId == null ? AUSTIN : r.domainId, k -> new ArrayList<>()).add(r);
        }
        Map<Long, Result> out = new LinkedHashMap<>();
        BigDecimal austinPeak = BigDecimal.ZERO;
        for (Map.Entry<Long, List<UnitRow>> e : byDomain.entrySet()) {
            Result r = one(e.getValue(), basis, kind, days, false);
            out.put(e.getKey(), r);
            austinPeak = austinPeak.add(r.quantity);
        }
        Result total = "peak".equals(basis)
                ? new Result(austinPeak, unitCount(rows, false), codes(rows), daysWithRows(rows, days), daysNoCount(rows, days))
                : one(new ArrayList<>(rows), basis, kind, days, true);
        out.put(AUSTIN, total);
        return out;
    }

    private static Result one(List<UnitRow> rows, String basis, Kind kind, List<LocalDate> days, boolean austin) {
        BigDecimal q;
        switch (basis) {
            case "any_day":
                q = sum(maxPerUnit(rows, kind, null, austin));
                break;
            case "last_day":
                q = sum(maxPerUnit(rows, kind, days.get(days.size() - 1), austin));
                break;
            case "peak":
                q = max(dailySums(rows, kind).values());
                break;
            case "average":
                q = sum(dailySums(rows, kind).values()).divide(BigDecimal.valueOf(days.size()), 4, RoundingMode.HALF_UP);
                break;
            default:
                throw new IllegalArgumentException("Unknown period basis " + basis);
        }
        return new Result(q, unitCount(rows, austin), codes(rows), daysWithRows(rows, days), daysNoCount(rows, days));
    }

    private static String unitKey(UnitRow r, boolean austin) {
        String k = r.unitKind + ":" + r.unitId;
        // Implied top-ups have no unit identity of their own, so Austin-level they stay per domain.
        return austin && UnitRow.IMPLIED.equals(r.unitKind) ? k + "@" + r.domainId : k;
    }

    private static BigDecimal q(UnitRow r, Kind kind) {
        return kind == Kind.REPORT ? r.reportQty : r.billQty;
    }

    /** The highest value of each unit on any day (or only on {@code onlyDay}). */
    private static Map<String, BigDecimal> maxPerUnit(List<UnitRow> rows, Kind kind, LocalDate onlyDay, boolean austin) {
        Map<String, BigDecimal> m = new HashMap<>();
        for (UnitRow r : rows) {
            if (onlyDay != null && !r.day.equals(onlyDay)) {
                continue;
            }
            m.merge(unitKey(r, austin), q(r, kind), BigDecimal::max);
        }
        return m;
    }

    private static Map<LocalDate, BigDecimal> dailySums(List<UnitRow> rows, Kind kind) {
        Map<LocalDate, BigDecimal> m = new HashMap<>();
        for (UnitRow r : rows) {
            m.merge(r.day, q(r, kind), BigDecimal::add);
        }
        return m;
    }

    private static BigDecimal sum(Map<?, BigDecimal> m) {
        return sum(m.values());
    }

    private static BigDecimal sum(Collection<BigDecimal> c) {
        BigDecimal s = BigDecimal.ZERO;
        for (BigDecimal b : c) {
            s = s.add(b);
        }
        return s;
    }

    private static BigDecimal max(Collection<BigDecimal> c) {
        BigDecimal s = BigDecimal.ZERO;
        for (BigDecimal b : c) {
            s = s.max(b);
        }
        return s;
    }

    private static int unitCount(Collection<UnitRow> rows, boolean austin) {
        Set<String> keys = new HashSet<>();
        for (UnitRow r : rows) {
            keys.add(unitKey(r, austin) + (austin ? "" : "@" + r.domainId));
        }
        return keys.size();
    }

    private static Set<String> codes(Collection<UnitRow> rows) {
        Set<String> s = new TreeSet<>();
        for (UnitRow r : rows) {
            for (String[] e : r.exceptions) {
                s.add(e[0]);
            }
        }
        return s;
    }

    private static int daysWithRows(Collection<UnitRow> rows, List<LocalDate> days) {
        Set<LocalDate> d = new HashSet<>();
        for (UnitRow r : rows) {
            d.add(r.day);
        }
        d.retainAll(days);
        return d.size();
    }

    /** Days whose every row is a "no count" row: the domain had no directory count and no override that day. */
    private static int daysNoCount(Collection<UnitRow> rows, List<LocalDate> days) {
        Map<LocalDate, Boolean> allNoCount = new HashMap<>();
        for (UnitRow r : rows) {
            allNoCount.merge(r.day, r.hasException("no_count"), (a, b) -> a && b);
        }
        int n = 0;
        for (LocalDate d : days) {
            if (Boolean.TRUE.equals(allNoCount.get(d))) {
                n++;
            }
        }
        return n;
    }

    /** The basis a product applies to the period: its report basis for a report, its billing basis for a bill (null when it is not billable). */
    public static String basisOf(Product p, Kind kind) {
        return kind == Kind.REPORT ? p.reportBasis : p.billingBasis;
    }
}
