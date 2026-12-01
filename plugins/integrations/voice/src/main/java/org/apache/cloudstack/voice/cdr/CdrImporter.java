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
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import org.apache.cloudstack.voice.carrier.CdrRow;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Upserts CDR rows on {@code (provider, Call ID, Date Time)} (DESIGN 6.2). New rows are attributed on the way in. A row seen again with a different
 * price is re-rated if unbilled, and listed as a {@code price_changed} exception, not touched, if billed. Nothing is ever deleted.
 */
public class CdrImporter {
    private static final Logger LOG = LogManager.getLogger(CdrImporter.class);
    private static final BigDecimal GST = new BigDecimal("1.1");
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final int BATCH = 500;

    /** What one pass did. {@code insertedStarts} are the call times of the new rows (the reconciliation counts those in closed periods). */
    public static class Stats {
        public int inserted;
        public int updated;
        public int unchanged;
        public int priceChanged;
        public int invalid;
        public final List<Instant> insertedStarts = new ArrayList<>();
        public final Set<LocalDate> usageDays = new HashSet<>();

        @Override
        public String toString() {
            return inserted + " new, " + updated + " re-priced, " + priceChanged + " price exceptions, " + unchanged + " known, " + invalid + " unreadable";
        }
    }

    /** A CSV row in storage form. */
    static final class Parsed {
        CdrRow raw;
        String callId;
        String carrierTime;
        Instant start;
        LocalDate usageDay;
        String direction;
        String state;
        int duration;
        BigDecimal priceInc;
        BigDecimal costEx;
        String divertDid;
        String divertMasked;
    }

    /** Null when the row cannot be stored (no Call ID, a bad time or a bad number). */
    static Parsed parse(CdrRow r, ZoneId carrierZone) {
        try {
            if (StringUtils.isBlank(r.callId) || StringUtils.isBlank(r.dateTime)) {
                return null;
            }
            Parsed p = new Parsed();
            p.raw = r;
            p.callId = StringUtils.left(r.callId.trim(), 128);
            p.carrierTime = r.dateTime.trim();
            p.start = CdrTime.startUtc(p.carrierTime, carrierZone);
            p.usageDay = CdrTime.usageDay(p.start);
            p.direction = StringUtils.defaultString(r.direction).trim().toLowerCase();
            p.state = StringUtils.left(StringUtils.defaultString(r.state).trim().toUpperCase(), 16);
            p.duration = StringUtils.isBlank(r.duration) ? 0 : Integer.parseInt(r.duration.trim());
            p.priceInc = StringUtils.isBlank(r.price) ? BigDecimal.ZERO : new BigDecimal(r.price.trim());
            p.costEx = costEx(p.priceInc);
            p.divertDid = CdrMask.divertDid(r.divertReason);
            p.divertMasked = CdrMask.mask(r.divertReason);
            return p;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** OTW's price is GST inclusive (DESIGN 6.1): ex GST is a tenth less, to 6 decimal places. */
    public static BigDecimal costEx(BigDecimal priceInc) {
        return priceInc.divide(GST, 6, RoundingMode.HALF_UP);
    }

    private static boolean outbound(String direction) {
        return "outbound".equals(direction);
    }

    /** Parses a CSV batch: unreadable rows are counted, and a repeated {@code (Call ID, Date Time)} within the batch is kept once. */
    static List<Parsed> parseBatch(List<CdrRow> rows, ZoneId carrierZone, Stats st) {
        Set<String> seen = new HashSet<>();
        List<Parsed> ordered = new ArrayList<>();
        for (CdrRow r : rows) {
            Parsed p = parse(r, carrierZone);
            if (p == null) {
                st.invalid++;
            } else if (seen.add(p.callId + "\u0001" + p.carrierTime)) {
                ordered.add(p);
            }
        }
        return ordered;
    }

    /** A row already held. */
    static final class Known {
        long id;
        BigDecimal priceInc;
        boolean billed;
        String invoiceNumber;
        String exception;
    }

    /** What to do with a batch: insert {@code fresh}; re-price, flag or stamp the rest. */
    static final class Plan {
        final List<Parsed> fresh = new ArrayList<>();
        final List<Object[]> repriced = new ArrayList<>();
        final List<Object[]> flagged = new ArrayList<>();
        final List<Object[]> invoiced = new ArrayList<>();
    }

    /**
     * Sorts a batch against the rows held, on {@code (Call ID, Date Time)}: new rows are inserted; a known row with another price is re-priced when
     * unbilled and flagged {@code price_changed} when billed; a known row without an invoice number takes the one the batch carries. Everything else
     * is unchanged.
     */
    static Plan plan(List<Parsed> ordered, Map<String, Known> existing, Stats st) {
        Plan plan = new Plan();
        for (Parsed p : ordered) {
            Known e = existing.get(p.callId + "\u0001" + p.carrierTime);
            if (e == null) {
                plan.fresh.add(p);
                continue;
            }
            boolean changed = false;
            if (e.priceInc.compareTo(p.priceInc) != 0) {
                if (e.billed) {
                    if (e.exception == null) {
                        plan.flagged.add(new Object[] {e.id});
                    }
                    st.priceChanged++;
                } else {
                    plan.repriced.add(new Object[] {p.priceInc, p.costEx, e.id});
                    st.updated++;
                    st.usageDays.add(p.usageDay);
                }
                changed = true;
            }
            if (e.invoiceNumber == null && StringUtils.isNotBlank(p.raw.invoiceNumber)) {
                plan.invoiced.add(new Object[] {StringUtils.left(p.raw.invoiceNumber.trim(), 32), e.id});
                changed = true;
            }
            if (!changed) {
                st.unchanged++;
            }
        }
        return plan;
    }

    public Stats importRows(long providerId, List<CdrRow> rows, String origin, ZoneId carrierZone, CdrAttributor.Lookups lookups, Instant now) {
        Stats st = new Stats();
        List<Parsed> ordered = parseBatch(rows, carrierZone, st);
        Instant min = null;
        Instant max = null;
        for (Parsed p : ordered) {
            min = min == null || p.start.isBefore(min) ? p.start : min;
            max = max == null || p.start.isAfter(max) ? p.start : max;
        }
        if (ordered.isEmpty()) {
            return st;
        }
        Map<String, Known> existing = new HashMap<>();
        for (VoiceDb.Row e : VoiceDb.query("SELECT id, call_id, carrier_time, price_inc, bill_snapshot_id, invoice_number, exception FROM cloud.voice_cdr "
                + "WHERE provider_id = ? AND start_utc >= ? AND start_utc <= ?", providerId, min, max)) {
            Known k = new Known();
            k.id = e.lng("id", 0);
            k.priceInc = new BigDecimal(e.str("price_inc"));
            k.billed = e.get("bill_snapshot_id") != null;
            k.invoiceNumber = e.str("invoice_number");
            k.exception = e.str("exception");
            existing.put(e.str("call_id") + "\u0001" + e.str("carrier_time"), k);
        }
        Plan plan = plan(ordered, existing, st);
        List<Parsed> fresh = plan.fresh;
        List<Object[]> repriced = plan.repriced;
        List<Object[]> flagged = plan.flagged;
        List<Object[]> invoiced = plan.invoiced;
        insert(providerId, fresh, origin, lookups, now, st);
        batchUpdate("UPDATE cloud.voice_cdr SET price_inc = ?, cost_ex = ?, rated = NULL, charge_ex = NULL, rate_error = NULL WHERE id = ? AND bill_snapshot_id IS NULL", repriced);
        batchUpdate("UPDATE cloud.voice_cdr SET exception = 'price_changed' WHERE id = ? AND exception IS NULL", flagged);
        batchUpdate("UPDATE cloud.voice_cdr SET invoice_number = ? WHERE id = ? AND invoice_number IS NULL", invoiced);
        return st;
    }

    private void insert(long providerId, List<Parsed> fresh, String origin, CdrAttributor.Lookups lookups, Instant now, Stats st) {
        if (fresh.isEmpty()) {
            return;
        }
        for (int from = 0; from < fresh.size(); from += BATCH) {
            List<Parsed> part = fresh.subList(from, Math.min(fresh.size(), from + BATCH));
            // attribution reads through other connections, so it is done before the insert batch opens its own
            List<Object[]> values = new ArrayList<>();
            for (Parsed p : part) {
                CdrAttributor.Result a = CdrAttributor.attribute(lookups, outbound(p.direction), digitsOrNull(p.raw.source), digitsOrNull(p.raw.destination),
                        StringUtils.trimToNull(p.raw.sipAuthUser), p.divertDid, p.start);
                values.add(new Object[] {providerId, p.callId, p.carrierTime, p.start, p.usageDay, StringUtils.left(p.direction, 8), p.state, p.duration,
                    StringUtils.left(StringUtils.trimToNull(p.raw.rateplan), 64), p.priceInc, StringUtils.left(StringUtils.trimToNull(p.raw.source), 32),
                    StringUtils.left(StringUtils.trimToNull(p.raw.destination), 32), StringUtils.left(StringUtils.trimToNull(p.raw.sipAuthUser), 32), p.divertMasked,
                    StringUtils.left(p.divertDid, 20), a.trunkId, a.didId, a.domainId, a.how, p.costEx, origin,
                    StringUtils.left(StringUtils.trimToNull(p.raw.invoiceNumber), 32), now});
            }
            int[] counts = VoiceDb.run(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO cloud.voice_cdr (provider_id, call_id, carrier_time, start_utc, usage_day, direction, state, "
                        + "duration_s, rateplan, price_inc, source, destination, sip_auth_user, divert_masked, divert_did, trunk_id, did_id, domain_id, attribution, cost_ex, "
                        + "origin, invoice_number, imported) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                    for (Object[] v : values) {
                        bind(ps, v);
                        ps.addBatch();
                    }
                    return ps.executeBatch();
                }
            });
            for (int i = 0; i < counts.length; i++) {
                // executeBatch reports SUCCESS_NO_INFO (-2) on some drivers: a lost INSERT IGNORE race is then counted as new, which is harmless
                if (counts[i] != 0) {
                    st.inserted++;
                    st.insertedStarts.add(part.get(i).start);
                    st.usageDays.add(part.get(i).usageDay);
                }
            }
        }
    }

    private static String digitsOrNull(String s) {
        String d = s == null ? "" : s.replaceAll("[^0-9]", "");
        return d.isEmpty() ? null : d;
    }

    private static void batchUpdate(String sql, List<Object[]> rows) {
        if (rows.isEmpty()) {
            return;
        }
        VoiceDb.run(c -> {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                for (Object[] r : rows) {
                    bind(ps, r);
                    ps.addBatch();
                }
                return ps.executeBatch();
            }
        });
    }

    static void bind(PreparedStatement ps, Object[] params) throws java.sql.SQLException {
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            if (p == null) {
                ps.setObject(i + 1, null);
            } else if (p instanceof Instant) {
                ps.setTimestamp(i + 1, Timestamp.from((Instant) p), Calendar.getInstance(UTC));
            } else if (p instanceof LocalDate) {
                ps.setDate(i + 1, java.sql.Date.valueOf((LocalDate) p));
            } else {
                ps.setObject(i + 1, p);
            }
        }
    }

    /**
     * Retries attribution of unbilled calls that matched nothing: an admin may have added the assignment since (DESIGN 6.2 item 5). A call that now has a
     * domain is rated again. Returns how many were attributed.
     */
    public int reattribute(long providerId, CdrAttributor.Lookups lookups) {
        int n = 0;
        long afterId = 0;
        Instant floor = Instant.now().minusSeconds(60L * 86400);
        // walks every unattributed row in id order, 5000 at a time, so calls that can never be attributed do not starve the ones that can
        while (true) {
            List<VoiceDb.Row> rows = VoiceDb.query("SELECT id, direction, source, destination, sip_auth_user, divert_did, start_utc FROM cloud.voice_cdr "
                    + "WHERE provider_id = ? AND attribution = 'none' AND bill_snapshot_id IS NULL AND start_utc >= ? AND id > ? ORDER BY id LIMIT 5000",
                    providerId, floor, afterId);
            List<Object[]> updates = new ArrayList<>();
            for (VoiceDb.Row r : rows) {
                afterId = r.lng("id", 0);
                CdrAttributor.Result a = CdrAttributor.attribute(lookups, outbound(r.str("direction")), digitsOrNull(r.str("source")), digitsOrNull(r.str("destination")),
                        r.str("sip_auth_user"), r.str("divert_did"), r.instant("start_utc"));
                if (a.attributed()) {
                    updates.add(new Object[] {a.trunkId, a.didId, a.domainId, a.how, r.lng("id", 0)});
                    n++;
                }
            }
            batchUpdate("UPDATE cloud.voice_cdr SET trunk_id = ?, did_id = ?, domain_id = ?, attribution = ?, rated = NULL, charge_ex = NULL, rate_error = NULL "
                    + "WHERE id = ? AND bill_snapshot_id IS NULL AND attribution = 'none'", updates);
            if (rows.size() < 5000) {
                break;
            }
        }
        if (n > 0) {
            LOG.info("Voice CDR: {} previously unattributed calls now have a domain", n);
        }
        return n;
    }
}
