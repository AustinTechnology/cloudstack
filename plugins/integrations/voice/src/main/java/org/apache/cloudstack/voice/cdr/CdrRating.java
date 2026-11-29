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
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.spi.CallToRate;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.RatedCall;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;

/**
 * Rating after import (DESIGN 6.2 item 7): every unbilled call that has a domain and no rating yet goes to {@code VoiceRatingService}, which is pure.
 * What the CDR lane adds is the state the pure function cannot see: the seconds of a plan allowance already used in the trunk's period (6.5), and,
 * after each pass, the day's usage totals and the international spend alert (6.12).
 *
 * <p>Allowance pools are order dependent ("calls consume it in start order"), so for a trunk on an allowance plan the unbilled calls of the month
 * after the earliest new call are rated again, in start order. Billed calls are never touched: a late call in a billed month uses the allowance the
 * billed calls left (the sum of their plan seconds), then overage rates.</p>
 */
public class CdrRating {
    private static final Logger LOG = LogManager.getLogger(CdrRating.class);
    private static final int PAGE = 1000;
    private static final int RATE_CHUNK = 500;
    private static final int MAX_PAGES = 50;

    @Inject
    private VoiceServices services;
    @Inject
    private CdrOfferings offerings;
    @Inject
    private VoiceAlerts alerts;
    @Inject
    private HistoryService history;
    @Inject
    private DomainDao domainDao;

    /** One row waiting for a rate. */
    private static final class Pending {
        long id;
        Instant start;
        CallToRate call;
        Long domainId;
    }

    /** Rates what is waiting for the provider. Returns the number of calls rated; the usage days touched go into {@code days}. */
    public int ratePending(long providerId, Set<LocalDate> days, Instant now) {
        int total = 0;
        // a missing offering is fixed by the admin (a default offering, a trunk offering), not by the call: unbilled no_offering rows are rated again each pass
        VoiceDb.update("UPDATE cloud.voice_cdr SET rated = NULL, charge_ex = NULL, plan_seconds = 0, rate_error = NULL WHERE provider_id = ? AND rate_error = 'no_offering' AND bill_snapshot_id IS NULL", providerId);
        Set<Long> domains = new HashSet<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            List<Pending> rows = select(providerId);
            if (rows.isEmpty()) {
                break;
            }
            if (invalidateLaterAllowanceRows(providerId, rows)) {
                continue;
            }
            Map<String, List<Pending>> allowance = new LinkedHashMap<>();
            List<Pending> plain = new ArrayList<>();
            Map<String, Integer> allowanceOf = new HashMap<>();
            for (Pending p : rows) {
                String group = null;
                if (p.call.trunkId != null) {
                    group = p.call.trunkId + "/" + CdrTime.monthStart(p.start).getEpochSecond();
                    if (!allowanceOf.containsKey(group)) {
                        Integer a = offerings.allowanceSeconds(p.call.trunkId, p.start);
                        allowanceOf.put(group, a == null ? -1 : a);
                    }
                }
                if (group != null && allowanceOf.get(group) >= 0) {
                    allowance.computeIfAbsent(group, g -> new ArrayList<>()).add(p);
                } else {
                    plain.add(p);
                }
            }
            List<Object[]> results = new ArrayList<>();
            try {
                for (int i = 0; i < plain.size(); i += RATE_CHUNK) {
                    List<Pending> part = plain.subList(i, Math.min(plain.size(), i + RATE_CHUNK));
                    collect(part, services.rating().rate(calls(part)), results, now);
                }
                for (List<Pending> group : allowance.values()) {
                    rateAllowanceGroup(providerId, group, results, now);
                }
            } catch (UnsupportedOperationException e) {
                LOG.warn("Voice CDR: the rating lane is not installed; {} calls stay unrated", rows.size());
                break;
            } catch (RuntimeException e) {
                LOG.warn("Voice CDR: rating stopped, the rest is retried next pass: {}", e.getMessage(), e);
                store(results);
                total += results.size();
                break;
            }
            store(results);
            total += results.size();
            for (Pending p : rows) {
                days.add(CdrTime.usageDay(p.start));
                if (p.domainId != null) {
                    domains.add(p.domainId);
                }
            }
            if (rows.size() < PAGE) {
                break;
            }
        }
        for (Long d : domains) {
            checkInternational(d, now);
        }
        return total;
    }

    private List<Pending> select(long providerId) {
        List<Pending> out = new ArrayList<>();
        for (VoiceDb.Row r : VoiceDb.query("SELECT id, start_utc, direction, duration_s, rateplan, source, destination, state, cost_ex, trunk_id, domain_id "
                + "FROM cloud.voice_cdr WHERE provider_id = ? AND bill_snapshot_id IS NULL AND rated IS NULL AND domain_id IS NOT NULL ORDER BY start_utc, id LIMIT " + PAGE,
                providerId)) {
            Pending p = new Pending();
            p.id = r.lng("id", 0);
            p.start = r.instant("start_utc");
            p.domainId = r.lng("domain_id");
            CallToRate c = new CallToRate();
            c.cdrId = p.id;
            c.startUtc = p.start;
            c.direction = "outbound".equals(r.str("direction")) ? "out" : "in";
            c.durationSeconds = r.integer("duration_s", 0);
            c.rateplan = r.str("rateplan");
            c.source = r.str("source");
            c.destination = r.str("destination");
            c.state = r.str("state");
            c.costEx = new BigDecimal(r.str("cost_ex"));
            c.trunkId = r.lng("trunk_id");
            c.domainId = p.domainId;
            p.call = c;
            out.add(p);
        }
        return out;
    }

    /**
     * For a trunk on an allowance plan, a new call may start before calls that were already rated for the same month: those consumed the allowance
     * in the wrong order, so they are rated again. True when any row was reset (the caller then reads the pending rows afresh).
     */
    private boolean invalidateLaterAllowanceRows(long providerId, List<Pending> rows) {
        Map<String, Instant> earliest = new LinkedHashMap<>();
        Map<String, Long> trunkOf = new HashMap<>();
        for (Pending p : rows) {
            if (p.call.trunkId != null) {
                String g = p.call.trunkId + "/" + CdrTime.monthStart(p.start).getEpochSecond();
                earliest.putIfAbsent(g, p.start);
                trunkOf.put(g, p.call.trunkId);
            }
        }
        boolean any = false;
        for (Map.Entry<String, Instant> e : earliest.entrySet()) {
            Instant from = e.getValue();
            if (offerings.allowanceSeconds(trunkOf.get(e.getKey()), from) == null) {
                continue;
            }
            int n = VoiceDb.update("UPDATE cloud.voice_cdr SET rated = NULL, charge_ex = NULL, plan_seconds = 0, rate_error = NULL WHERE provider_id = ? AND trunk_id = ? "
                    + "AND bill_snapshot_id IS NULL AND rated IS NOT NULL AND start_utc > ? AND start_utc < ?", providerId, trunkOf.get(e.getKey()), from, CdrTime.monthEnd(from));
            any |= n > 0;
        }
        return any;
    }

    private static List<CallToRate> calls(List<Pending> part) {
        List<CallToRate> l = new ArrayList<>();
        for (Pending p : part) {
            l.add(p.call);
        }
        return l;
    }

    private void rateAllowanceGroup(long providerId, List<Pending> group, List<Object[]> results, Instant now) {
        Pending first = group.get(0);
        Instant from = CdrTime.monthStart(first.start);
        VoiceDb.Row used = VoiceDb.queryOne("SELECT COALESCE(SUM(plan_seconds), 0) AS n FROM cloud.voice_cdr WHERE provider_id = ? AND trunk_id = ? AND start_utc >= ? AND start_utc < ? "
                + "AND (bill_snapshot_id IS NOT NULL OR (rated IS NOT NULL AND start_utc < ?))", providerId, first.call.trunkId, from, CdrTime.monthEnd(first.start), first.start);
        long usedSeconds = used == null ? 0 : used.lng("n", 0);
        for (Pending p : group) {
            p.call.allowanceUsedSeconds = (int) Math.min(Integer.MAX_VALUE, usedSeconds);
            List<RatedCall> r = services.rating().rate(java.util.Collections.singletonList(p.call));
            collect(java.util.Collections.singletonList(p), r, results, now);
            if (!r.isEmpty()) {
                usedSeconds += r.get(0).planSeconds;
            }
        }
    }

    private static void collect(List<Pending> part, List<RatedCall> rated, List<Object[]> out, Instant now) {
        Map<Long, RatedCall> byId = new HashMap<>();
        for (RatedCall r : rated) {
            byId.put(r.cdrId, r);
        }
        for (Pending p : part) {
            RatedCall r = byId.get(p.id);
            if (r == null) {
                out.add(new Object[] {null, null, null, 0, "rating_missing", now, p.id});
            } else {
                out.add(new Object[] {r.category, r.offeringId, r.chargeEx, r.planSeconds, r.rateError, now, p.id});
            }
        }
    }

    private static void store(List<Object[]> results) {
        if (results.isEmpty()) {
            return;
        }
        VoiceDb.run(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE cloud.voice_cdr SET category = ?, offering_id = ?, charge_ex = ?, plan_seconds = ?, rate_error = ?, rated = ? "
                    + "WHERE id = ? AND bill_snapshot_id IS NULL")) {
                for (Object[] r : results) {
                    CdrImporter.bind(ps, r);
                    ps.addBatch();
                }
                return ps.executeBatch();
            }
        });
    }

    // ---------------------------------------------------------------- usage

    /** Rebuilds the whole AWST day for domains and trunks (DESIGN 1.3 {@code voice_usage_daily}). Billing never reads it. */
    public void rebuildUsage(Set<LocalDate> days, Instant now) {
        for (LocalDate day : days) {
            Instant from = day.atStartOfDay(CdrTime.PERTH).toInstant();
            Instant to = day.plusDays(1).atStartOfDay(CdrTime.PERTH).toInstant();
            VoiceDb.update("DELETE FROM cloud.voice_usage_daily WHERE usage_day = ?", java.sql.Date.valueOf(day));
            VoiceDb.update("INSERT INTO cloud.voice_usage_daily (usage_day, domain_id, subject_type, subject_key, category, calls, seconds, cost_ex, charge_ex, built) "
                    + "SELECT usage_day, COALESCE(domain_id, 0), 'domain', '', COALESCE(category, 'uncategorised'), SUM(CASE WHEN state = 'ANSWERED' THEN 1 ELSE 0 END), SUM(duration_s), "
                    + "SUM(cost_ex), SUM(COALESCE(charge_ex, 0)), ? FROM cloud.voice_cdr WHERE start_utc >= ? AND start_utc < ? "
                    + "GROUP BY usage_day, COALESCE(domain_id, 0), COALESCE(category, 'uncategorised')", now, from, to);
            VoiceDb.update("INSERT INTO cloud.voice_usage_daily (usage_day, domain_id, subject_type, subject_key, category, calls, seconds, cost_ex, charge_ex, built) "
                    + "SELECT usage_day, COALESCE(domain_id, 0), 'trunk', CAST(trunk_id AS CHAR), COALESCE(category, 'uncategorised'), SUM(CASE WHEN state = 'ANSWERED' THEN 1 ELSE 0 END), SUM(duration_s), "
                    + "SUM(cost_ex), SUM(COALESCE(charge_ex, 0)), ? FROM cloud.voice_cdr WHERE start_utc >= ? AND start_utc < ? AND trunk_id IS NOT NULL "
                    + "GROUP BY usage_day, COALESCE(domain_id, 0), trunk_id, COALESCE(category, 'uncategorised')", now, from, to);
        }
    }

    // ---------------------------------------------------------------- international alert (D24)

    /**
     * One alert (type 122) per domain per period when the domain's rated International charges in the open period pass
     * {@code voice.international.alert.amount} (default $100, 0 turns it off), plus a History entry. It never blocks calls. The once-per-period rule is
     * a row in {@code voice_cdr_alert}, so a restart does not repeat it.
     */
    void checkInternational(long domainId, Instant now) {
        try {
            BigDecimal limit = new BigDecimal(String.valueOf(VoiceConfig.InternationalAlertAmount.valueIn(domainId)).trim());
            if (limit.signum() <= 0) {
                return;
            }
            Instant from = CdrTime.monthStart(now);
            VoiceDb.Row r = VoiceDb.queryOne("SELECT COALESCE(SUM(charge_ex), 0) AS amount FROM cloud.voice_cdr WHERE domain_id = ? AND category = 'international' "
                    + "AND start_utc >= ? AND start_utc < ?", domainId, from, CdrTime.monthEnd(now));
            BigDecimal spent = r == null ? BigDecimal.ZERO : new BigDecimal(r.str("amount"));
            if (spent.compareTo(limit) <= 0) {
                return;
            }
            String period = CdrTime.monthKey(now);
            int n = VoiceDb.update("INSERT IGNORE INTO cloud.voice_cdr_alert (domain_id, period_key, kind, amount, raised) VALUES (?, ?, 'international', ?, ?)", domainId, period, spent, now);
            if (n == 0) {
                return;
            }
            DomainVO d = domainDao.findById(domainId);
            String name = d == null ? "domain " + domainId : d.getName();
            String text = String.format("International calls of %s have reached $%s ex GST in %s (alert level $%s). Calls are not blocked.", name,
                    spent.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), period, limit.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            alerts.raise("Voice international spend: " + name, text);
            if (d != null) {
                history.record("usage", d.getUuid(), "VOICE.INTERNATIONAL.ALERT", text, null);
            }
        } catch (RuntimeException e) {
            LOG.warn("Voice CDR: international spend check for domain {} failed: {}", domainId, e.getMessage());
        }
    }
}
