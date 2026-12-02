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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Row;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.unifios.core.ControllerHistory.EventRow;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.OfferingRow;

/**
 * The billing rules of DESIGN 8.2 (P6) as pure functions of the controller history, so every rule is a table test.
 * <ul>
 * <li>A controller is billable from {@code CREATED} to {@code DELETED}, and from each {@code RESTORED} to the next {@code DELETED}. {@code DELETED} is
 * written at the delete request, so the retained days are never billed.</li>
 * <li>Billing is per second, clipped to {@code [from, to)}; quantity is billable seconds over period seconds, in controller-months, to 4 decimals.</li>
 * <li>Grace: a controller whose first interval (create to delete) lasted 24 h or less contributes nothing at all.</li>
 * <li>Status is not looked at: Error and Setup required are billed. A size cannot change in place (an offering is immutable once used and there is no
 * resize command), so every controller has one meter for its life.</li>
 * </ul>
 */
public final class UsageCalculator {
    public static final Duration GRACE = Duration.ofHours(24);
    public static final int SCALE = 4;
    private static final int MAX_NAMES = 12;

    private UsageCalculator() {
    }

    /** One billable stretch of a controller; {@code end} is null while it is still running. */
    public static final class Interval {
        public final Instant start;
        public final Instant end;

        Interval(Instant start, Instant end) {
            this.start = start;
            this.end = end;
        }
    }

    /** The outcome for one period. */
    public static final class Usage {
        public final List<Row> rows;
        /** Domain id to the reasons the period cannot be billed for it. */
        public final Map<Long, List<String>> problems;
        public final String snapshotKey;

        Usage(List<Row> rows, Map<Long, List<String>> problems, String snapshotKey) {
            this.rows = rows;
            this.problems = problems;
            this.snapshotKey = snapshotKey;
        }
    }

    /**
     * The billable intervals of one controller from its events (oldest first). Empty when there is no {@code CREATED} event. Duplicate or out-of-order
     * lifecycle events are ignored (a second CREATED, a DELETED with nothing open, a RESTORED while running).
     */
    public static List<Interval> intervals(List<EventRow> events) {
        List<Interval> out = new ArrayList<>();
        Instant open = null;
        boolean created = false;
        boolean first = true;
        for (EventRow e : events) {
            if ("CREATED".equals(e.type) && !created) {
                created = true;
                open = e.created;
            } else if ("RESTORED".equals(e.type) && created && open == null) {
                open = e.created;
            } else if ("DELETED".equals(e.type) && open != null) {
                boolean inGrace = first && Duration.between(open, e.created).compareTo(GRACE) <= 0;
                if (!inGrace) {
                    out.add(new Interval(open, e.created));
                }
                first = false;
                open = null;
            }
        }
        if (open != null) {
            out.add(new Interval(open, null));
        }
        return out;
    }

    /** Whole seconds of {@code i} inside {@code [from, to)}. */
    public static long secondsIn(Interval i, Instant from, Instant to) {
        Instant s = i.start.isAfter(from) ? i.start : from;
        Instant e = i.end == null || i.end.isAfter(to) ? to : i.end;
        return e.isAfter(s) ? Duration.between(s, e).getSeconds() : 0L;
    }

    public static Usage compute(BillingPeriod p, List<ControllerRow> controllers, List<OfferingRow> offerings, List<EventRow> events) {
        Map<Long, OfferingRow> off = new HashMap<>();
        for (OfferingRow o : offerings) {
            off.put(o.id, o);
        }
        Map<Long, List<EventRow>> byController = new HashMap<>();
        long maxEvent = 0;
        for (EventRow e : events) {
            // Every event is used for the intervals (the 24 h grace is judged on the whole life), but only those before the period's end tell the key
            // that something relevant happened.
            byController.computeIfAbsent(e.controllerId, k -> new ArrayList<>()).add(e);
            if (e.created.isBefore(p.to())) {
                maxEvent = Math.max(maxEvent, e.id);
            }
        }
        long periodSeconds = Math.max(1L, Duration.between(p.from(), p.to()).getSeconds());

        Map<Long, List<String>> problems = new TreeMap<>();
        Map<String, Group> groups = new TreeMap<>();
        for (ControllerRow c : controllers) {
            if (c.created != null && !c.created.isBefore(p.to())) {
                continue;
            }
            List<EventRow> ev = byController.getOrDefault(c.id, new ArrayList<>());
            ev.sort(Comparator.comparingLong(x -> x.id));
            List<Interval> ivs = intervals(ev);
            boolean hasCreate = false;
            for (EventRow e : ev) {
                hasCreate |= "CREATED".equals(e.type);
            }
            if (!hasCreate) {
                problems.computeIfAbsent(c.domainId, k -> new ArrayList<>()).add("controller " + c.name + " has no create event");
                continue;
            }
            long secs = 0;
            for (Interval i : ivs) {
                secs += secondsIn(i, p.from(), p.to());
            }
            if (secs == 0) {
                continue;
            }
            OfferingRow o = off.get(c.offeringId);
            if (o == null) {
                problems.computeIfAbsent(c.domainId, k -> new ArrayList<>()).add("controller " + c.name + " has an unknown size offering");
                continue;
            }
            BigDecimal price = o.priceMonthlyEx == null ? BigDecimal.ZERO : o.priceMonthlyEx;
            String key = c.domainId + "|" + o.meterKey + "|" + price.stripTrailingZeros().toPlainString();
            Group g = groups.computeIfAbsent(key, k -> new Group(c.domainId, o.meterKey, price));
            g.seconds += secs;
            g.names.add(c.name);
        }

        List<Row> rows = new ArrayList<>();
        for (Group g : groups.values()) {
            BigDecimal qty = BigDecimal.valueOf(g.seconds).divide(BigDecimal.valueOf(periodSeconds), SCALE + 6, RoundingMode.HALF_UP).setScale(SCALE, RoundingMode.HALF_UP);
            if (qty.signum() == 0) {
                continue;
            }
            rows.add(new Row(g.domainId, meterOf(g.meterKey), qty, g.price, qty.toPlainString() + " controller-months: " + names(g.names)));
        }
        return new Usage(rows, problems, key(p, rows, maxEvent));
    }

    /** The Halo meter key of an offering's {@code meter_key}. */
    public static String meterOf(String meterKey) {
        return "unifios.controller." + meterKey;
    }

    private static String names(TreeSet<String> names) {
        List<String> n = new ArrayList<>(names);
        if (n.size() <= MAX_NAMES) {
            return String.join(", ", n);
        }
        return String.join(", ", n.subList(0, MAX_NAMES)) + " and " + (n.size() - MAX_NAMES) + " more";
    }

    /** Stable while nothing changes; changes with any row, the period, or any lifecycle event written before the period's end. */
    static String key(BillingPeriod p, List<Row> rows, long maxEventId) {
        StringBuilder sb = new StringBuilder();
        sb.append("unifios|").append(p.key()).append('|').append(p.from()).append('|').append(p.to()).append('\n');
        for (Row r : rows) {
            sb.append(r.domainId()).append('|').append(r.meterKey()).append('|').append(r.quantity().toPlainString()).append('|')
                    .append(r.unitPriceEx().stripTrailingZeros().toPlainString()).append('|').append(r.description()).append('\n');
        }
        sb.append(maxEventId);
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : d) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Group {
        final long domainId;
        final String meterKey;
        final BigDecimal price;
        long seconds;
        final TreeSet<String> names = new TreeSet<>();

        Group(long domainId, String meterKey, BigDecimal price) {
            this.domainId = domainId;
            this.meterKey = meterKey;
            this.price = price;
        }
    }
}
