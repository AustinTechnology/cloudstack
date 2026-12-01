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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * What Voice contributes to a Halo billing period (DESIGN 6.7 to 6.9): readiness, the snapshot HaloPSA reads, the lines of a preview, and the freeze
 * after a live apply.
 *
 * <p>A snapshot is exactly recomputable without a per-row table: a call belongs to it when it was imported and last rated at or before the moment the
 * snapshot was taken. Applying freezes those rows ({@code bill_snapshot_id}) first and then compares their totals with the snapshot; a difference
 * (a re-rate in between, or another snapshot already billed some of them) un-freezes them, marks the snapshot superseded and fails, which HaloPSA
 * reports as a conflict. Freezing first is what makes the check race-free: the rating pass only writes rows that are not frozen.</p>
 */
public class CdrBilling {
    private static final Logger LOG = LogManager.getLogger(CdrBilling.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final String COUNTED = "state = 'ANSWERED' AND duration_s > 0 AND COALESCE(category, '') <> 'excluded' AND (COALESCE(charge_ex, 0) > 0 OR plan_seconds > 0)";

    @Inject
    private ProviderStore providers;
    @Inject
    private CdrOfferings offerings;

    /** A domain's contribution to a period. */
    public static final class DomainBill {
        public long domainId;
        public long rows;
        public long calls;
        public long seconds;
        public BigDecimal amount = BigDecimal.ZERO;
        public long lateRows;
        public long lateCalls;
        public long lateSeconds;
        public BigDecimal lateAmount = BigDecimal.ZERO;
        public List<BillingMath.DidLine> did = new ArrayList<>();
        public int unpricedDids;
        public Map<Long, Long> allowanceLeft = new LinkedHashMap<>();

        public boolean empty() {
            return rows == 0 && lateRows == 0 && did.isEmpty();
        }
    }

    // ---------------------------------------------------------------- readiness (6.7)

    /** The reasons the period is not ready for the domain; empty when it is. */
    public List<String> notReadyReasons(BillingPeriod p, long domainId, boolean liveAllowed) {
        List<String> reasons = new ArrayList<>();
        Instant billingStart = CdrConfig.billingStart();
        List<Long> ids = providers.enabledIds();
        if (ids.isEmpty()) {
            reasons.add("no carrier provider is enabled");
        }
        for (Long provider : ids) {
            Map<LocalDate, Instant> fetched = new HashMap<>();
            Instant uninvoiced = null;
            for (VoiceDb.Row r : VoiceDb.query("SELECT kind, carrier_date, fetched_at FROM cloud.voice_cdr_coverage WHERE provider_id = ? AND ((kind = 'export' AND carrier_date BETWEEN ? AND ?) "
                    + "OR kind = 'uninvoiced')", provider, java.sql.Date.valueOf(CdrTime.carrierDate(p.from(), CdrConfig.carrierZone()).minusDays(1)),
                    java.sql.Date.valueOf(CdrTime.carrierDate(p.to(), CdrConfig.carrierZone()).plusDays(1)))) {
                if ("uninvoiced".equals(r.str("kind"))) {
                    uninvoiced = r.instant("fetched_at");
                } else {
                    fetched.put(java.time.LocalDate.parse(r.str("carrier_date").substring(0, 10)), r.instant("fetched_at"));
                }
            }
            for (String s : BillingMath.coverageReasons(p.from(), p.to(), CdrConfig.carrierZone(), CdrConfig.settle(), fetched, uninvoiced)) {
                if (!reasons.contains(s)) {
                    reasons.add(s);
                }
            }
        }
        for (VoiceDb.Row r : VoiceDb.query("SELECT rate_error, COUNT(*) AS n FROM cloud.voice_cdr WHERE domain_id = ? AND bill_snapshot_id IS NULL AND start_utc >= ? AND start_utc < ? "
                + "AND (rate_error IS NOT NULL OR rated IS NULL) GROUP BY rate_error", domainId, billingStart, p.to())) {
            reasons.add(rateReason(r.str("rate_error"), r.lng("n", 0)));
        }
        if (liveAllowed && p.from().isAfter(billingStart)) {
            Instant prevFrom = p.from().atZone(ZoneOffset.UTC).minusMonths(1).toInstant();
            if (VoiceDb.queryOne("SELECT id FROM cloud.voice_bill_snapshot WHERE domain_id = ? AND state = 'applied' AND period_to = ? LIMIT 1", domainId, p.from()) == null) {
                VoiceDb.Row any = VoiceDb.queryOne("SELECT COUNT(*) AS n FROM cloud.voice_cdr WHERE domain_id = ? AND start_utc >= ? AND start_utc < ? AND " + COUNTED,
                        domainId, prevFrom.isBefore(billingStart) ? billingStart : prevFrom, p.from());
                if (any != null && any.lng("n", 0) > 0) {
                    reasons.add("the previous period (" + prevFrom.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1) + ") has not been billed from Voice yet");
                }
            }
        }
        return reasons;
    }

    static String rateReason(String error, long n) {
        String calls = n + (n == 1 ? " call " : " calls ");
        if (error == null) {
            return calls + "not rated yet";
        }
        switch (error) {
            case "uncategorised":
                return calls + "without a category";
            case "no_offering":
                return calls + "without an offering";
            default:
                return calls + "with rating error " + error;
        }
    }

    // ---------------------------------------------------------------- the numbers of a period

    /**
     * The domains' calls and DID lines for the period. With {@code snapId} null this is the unbilled selection as of {@code at}; with a snapshot id it
     * is the rows frozen into that snapshot.
     */
    public Map<Long, DomainBill> compute(Instant from, Instant to, Long onlyDomain, Instant at, Long snapId) {
        Map<Long, DomainBill> out = new TreeMap<>();
        Instant start = CdrConfig.billingStart();
        List<Object> args = new ArrayList<>();
        args.add(from);
        StringBuilder sql = new StringBuilder("SELECT domain_id, (start_utc < ?) AS late, COUNT(*) AS n, SUM(CASE WHEN " + COUNTED + " THEN 1 ELSE 0 END) AS calls, "
                + "SUM(CASE WHEN " + COUNTED + " THEN duration_s ELSE 0 END) AS secs, COALESCE(SUM(charge_ex), 0) AS amount FROM cloud.voice_cdr WHERE domain_id IS NOT NULL AND ");
        if (snapId != null) {
            sql.append("bill_snapshot_id = ?");
            args.add(snapId);
        } else {
            sql.append("bill_snapshot_id IS NULL AND rated IS NOT NULL AND rate_error IS NULL AND imported <= ? AND rated <= ?");
            args.add(at);
            args.add(at);
        }
        sql.append(" AND start_utc >= ? AND start_utc < ?");
        args.add(start);
        args.add(to);
        if (onlyDomain != null) {
            sql.append(" AND domain_id = ?");
            args.add(onlyDomain);
        }
        sql.append(" GROUP BY domain_id, late");
        // the argument order is: late boundary, selection arguments, window, domain
        for (VoiceDb.Row r : VoiceDb.query(sql.toString(), args.toArray())) {
            DomainBill b = out.computeIfAbsent(r.lng("domain_id", 0), id -> {
                DomainBill d = new DomainBill();
                d.domainId = id;
                return d;
            });
            BigDecimal amount = new BigDecimal(r.str("amount"));
            if (r.bool("late")) {
                b.lateRows += r.lng("n", 0);
                b.lateCalls += r.lng("calls", 0);
                b.lateSeconds += r.lng("secs", 0);
                b.lateAmount = b.lateAmount.add(amount);
            } else {
                b.rows += r.lng("n", 0);
                b.calls += r.lng("calls", 0);
                b.seconds += r.lng("secs", 0);
                b.amount = b.amount.add(amount);
            }
        }
        didLines(to.minusSeconds(1), onlyDomain, out);
        return out;
    }

    /** DID lines: the numbers assigned to each domain at the last instant of the period, priced by their offering (DESIGN 6.5). No pro-rating. */
    private void didLines(Instant at, Long onlyDomain, Map<Long, DomainBill> out) {
        if (!VoiceDb.tableExists("voice_did")) {
            return;
        }
        List<Object> args = new ArrayList<>();
        args.add(at);
        args.add(at);
        String domainFilter = "";
        if (onlyDomain != null) {
            domainFilter = " AND a.domain_id = ?";
            args.add(onlyDomain);
        }
        Map<Long, Map<String, Map<BigDecimal, Integer>>> priced = new TreeMap<>();
        for (VoiceDb.Row r : VoiceDb.query("SELECT d.number, d.kind, d.range_size, a.domain_id FROM cloud.voice_did d JOIN cloud.voice_assignment a ON a.subject_type = 'did' "
                + "AND a.subject_key = d.number AND a.voided IS NULL AND (a.provider_id IS NULL OR a.provider_id = d.provider_id) AND a.valid_from <= ? "
                + "AND (a.valid_to IS NULL OR a.valid_to > ?) WHERE d.removed IS NULL" + domainFilter + " ORDER BY a.domain_id, d.number", args.toArray())) {
            long domain = r.lng("domain_id", 0);
            String type = BillingMath.didType(r.str("kind"), r.integer("range_size", 1));
            DomainBill b = out.computeIfAbsent(domain, id -> {
                DomainBill d = new DomainBill();
                d.domainId = id;
                return d;
            });
            Long offering = offerings.didOfferingId(r.str("number"), domain, at);
            BigDecimal price = offering == null ? null : offerings.didPrice(offering, type);
            if (price == null) {
                b.unpricedDids++;
                continue;
            }
            priced.computeIfAbsent(domain, k -> new LinkedHashMap<>()).computeIfAbsent(type, k -> new TreeMap<>()).merge(price, 1, Integer::sum);
        }
        for (Map.Entry<Long, Map<String, Map<BigDecimal, Integer>>> d : priced.entrySet()) {
            DomainBill b = out.get(d.getKey());
            for (String type : BillingMath.DID_TYPES) {
                Map<BigDecimal, Integer> counts = d.getValue().get(type);
                if (counts != null) {
                    b.did.add(BillingMath.didLine(type, counts));
                }
            }
        }
    }

    /** Seconds each allowance trunk of the domain has left in the period, for late calls (DESIGN 6.5, 6.8). */
    private Map<Long, Long> allowanceLeft(long domainId, Instant from, Instant to) {
        Map<Long, Long> left = new LinkedHashMap<>();
        for (VoiceDb.Row r : VoiceDb.query("SELECT trunk_id, COALESCE(SUM(plan_seconds), 0) AS used FROM cloud.voice_cdr WHERE domain_id = ? AND trunk_id IS NOT NULL AND start_utc >= ? AND start_utc < ? "
                + "GROUP BY trunk_id", domainId, from, to)) {
            Integer allowance = offerings.allowanceSeconds(r.lng("trunk_id", 0), to.minusSeconds(1));
            if (allowance != null) {
                left.put(r.lng("trunk_id", 0), Math.max(0, allowance - r.lng("used", 0)));
            }
        }
        return left;
    }

    // ---------------------------------------------------------------- Halo rows

    public static final String CALLS_METER = "voice.calls";

    /** The Halo rows of a domain's bill: one amount for the calls (in-period and true-ups together) and one line per DID type. */
    public static List<Object[]> haloRows(DomainBill b) {
        List<Object[]> rows = new ArrayList<>();
        if (b.calls + b.lateCalls > 0 || b.amount.add(b.lateAmount).signum() != 0) {
            rows.add(new Object[] {CALLS_METER, BigDecimal.ONE, BillingMath.cents(b.amount.add(b.lateAmount)),
                BillingMath.callDescription(b.calls + b.lateCalls, b.seconds + b.lateSeconds, b.lateCalls, b.lateSeconds)});
        }
        for (BillingMath.DidLine l : b.did) {
            rows.add(new Object[] {"voice.did." + l.type, l.quantity, l.unitPriceEx, l.description});
        }
        return rows;
    }

    // ---------------------------------------------------------------- snapshot (6.8)

    static String snapshotKey(String periodKey, Instant created) {
        return "voice|" + periodKey + "|" + created.toEpochMilli();
    }

    /** A snapshot taken for HaloPSA: its key and the bills it holds. */
    public static final class Snap {
        public final String key;
        public final Map<Long, DomainBill> bills;

        Snap(String key, Map<Long, DomainBill> bills) {
            this.key = key;
            this.bills = bills;
        }
    }

    /** Takes the snapshot HaloPSA previews: one {@code previewed} row per domain with anything to bill. */
    public Snap snapshot(BillingPeriod p) {
        Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Map<Long, DomainBill> bills = compute(p.from(), p.to(), null, at, null);
        for (DomainBill b : bills.values()) {
            if (b.empty()) {
                continue;
            }
            b.allowanceLeft = allowanceLeft(b.domainId, p.from(), p.to());
            VoiceDb.update("INSERT INTO cloud.voice_bill_snapshot (uuid, period_key, period_from, period_to, domain_id, calls, seconds, amount_ex, trueup_calls, trueup_seconds, "
                    + "trueup_amount_ex, did_lines_json, allowance_left_json, state, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,'previewed',?)",
                    UUID.randomUUID().toString(), p.key(), p.from(), p.to(), b.domainId, b.calls, b.seconds, b.amount, b.lateCalls, b.lateSeconds, b.lateAmount,
                    didJson(b), b.allowanceLeft.isEmpty() ? null : json(b.allowanceLeft), at);
        }
        return new Snap(snapshotKey(p.key(), at), bills);
    }

    private static String didJson(DomainBill b) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (BillingMath.DidLine d : b.did) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", d.type);
            m.put("quantity", d.quantity);
            m.put("unit_price_ex", d.unitPriceEx);
            m.put("description", d.description);
            l.add(m);
        }
        return l.isEmpty() ? null : json(l);
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Freezes the snapshot's rows after HaloPSA verified the lines (only after a live apply). Idempotent. Throws {@link IllegalStateException} when the
     * snapshot is no longer valid, after un-freezing whatever this call froze.
     */
    public void applied(String snapshotKey, String runUuid, Set<Long> domainIds) {
        String[] k = snapshotKey == null ? new String[0] : snapshotKey.split("\\|");
        if (k.length != 3 || !"voice".equals(k[0])) {
            throw new IllegalArgumentException("not a Voice snapshot key: " + snapshotKey);
        }
        Instant created = Instant.ofEpochMilli(Long.parseLong(k[2]));
        for (Long domain : domainIds) {
            VoiceDb.Row s = VoiceDb.queryOne("SELECT * FROM cloud.voice_bill_snapshot WHERE period_key = ? AND domain_id = ? AND created = ?", k[1], domain, created);
            if (s == null) {
                LOG.debug("Voice snapshot {}: nothing was previewed for domain {}", snapshotKey, domain);
                continue;
            }
            String state = s.str("state");
            if ("applied".equals(state)) {
                continue;
            }
            if ("superseded".equals(state)) {
                throw new IllegalStateException("The Voice snapshot of domain " + domain + " was superseded; preview the period again");
            }
            long id = s.lng("id", 0);
            Instant from = s.instant("period_from");
            Instant to = s.instant("period_to");
            VoiceDb.update("UPDATE cloud.voice_cdr SET bill_snapshot_id = ? WHERE domain_id = ? AND bill_snapshot_id IS NULL AND rated IS NOT NULL AND rate_error IS NULL "
                    + "AND start_utc >= ? AND start_utc < ? AND imported <= ? AND rated <= ?", id, domain, CdrConfig.billingStart(), to, created, created);
            DomainBill now = compute(from, to, domain, null, id).get(domain);
            boolean same = now != null && now.calls == s.lng("calls", 0) && now.seconds == s.lng("seconds", 0) && now.amount.compareTo(new BigDecimal(s.str("amount_ex"))) == 0
                    && now.lateCalls == s.lng("trueup_calls", 0) && now.lateSeconds == s.lng("trueup_seconds", 0) && now.lateAmount.compareTo(new BigDecimal(s.str("trueup_amount_ex"))) == 0;
            if (!same) {
                VoiceDb.update("UPDATE cloud.voice_cdr SET bill_snapshot_id = NULL WHERE bill_snapshot_id = ?", id);
                VoiceDb.update("UPDATE cloud.voice_bill_snapshot SET state = 'superseded' WHERE id = ? AND state = 'previewed'", id);
                throw new IllegalStateException("The Voice snapshot of domain " + domain + " no longer matches its calls (re-rated or already billed); preview the period again");
            }
            VoiceDb.update("UPDATE cloud.voice_bill_snapshot SET state = 'applied', halo_run_uuid = ?, applied = ? WHERE id = ? AND state = 'previewed'", runUuid, Instant.now(), id);
        }
    }
}
