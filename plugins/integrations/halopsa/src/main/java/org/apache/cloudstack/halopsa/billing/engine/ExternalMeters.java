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
package org.apache.cloudstack.halopsa.billing.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Readiness;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Row;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Snapshot;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ServiceClass;

/**
 * Asks each registered source what to bill, per Halo client: {@code ready} for all of the client's domains gives the proposed quantity, price and
 * description; otherwise the client's lines of that source are blocked with the reasons. Pure: no database, no Halo.
 */
public final class ExternalMeters {
    private static final int PRICE_SCALE = 4;

    private ExternalMeters() {
    }

    /** The external proposals plus the exceptions of the run (shown in the totals, as unmapped CloudStack usage is). */
    public static final class Result {
        private final List<ExternalQty> quantities = new ArrayList<>();
        private final Map<String, Integer> unmappedDomains = new TreeMap<>();
        private final Map<String, Integer> excludedRows = new TreeMap<>();
        private final Set<String> metersWithoutSku = new TreeSet<>();
        private final Set<String> sourcesRead = new TreeSet<>();

        public List<ExternalQty> getQuantities() {
            return quantities;
        }

        /** Domain id to row count of rows in a domain with no mapping. */
        public Map<String, Integer> getUnmappedDomains() {
            return unmappedDomains;
        }

        /** Class or billable reason to row count of rows deliberately not billed (internal, managed-service, not billable). */
        public Map<String, Integer> getExcludedRows() {
            return excludedRows;
        }

        public Set<String> getMetersWithoutSku() {
            return metersWithoutSku;
        }

        public Set<String> getSourcesRead() {
            return sourcesRead;
        }
    }

    public static BillingPeriod billingPeriod(Period period) {
        return new BillingPeriod("halo:" + period.id(), period.startUtc(), period.endUtc());
    }

    /**
     * @param skus   every SKU of the map; only enabled EXTERNAL ones in force on the period's last day are used
     * @param claims open claims: a client with a claimed line gets an explicit zero (or a blocked line) even when the source has no rows for it
     */
    public static Result collect(Period period, Collection<BillingMeterSource> sources, List<Sku> skus, List<Claim> claims, DomainAttribution da, Map<Long, String> clientNames) {
        Result out = new Result();
        BillingPeriod bp = billingPeriod(period);
        Instant at = period.lastDay().atStartOfDay().toInstant(ZoneOffset.UTC);
        List<Sku> ext = new ArrayList<>();
        for (Sku s : skus) {
            if (s.isExternal() && s.getMeterKey() != null && s.appliesOn(period.lastDay())) {
                ext.add(s);
            }
        }
        if (ext.isEmpty()) {
            return out;
        }
        Set<Long> served = new LinkedHashSet<>();
        for (BillingMeterSource src : sources) {
            List<Sku> mine = new ArrayList<>();
            Set<String> keys = new LinkedHashSet<>();
            Map<String, MeterDef.Kind> kinds = new LinkedHashMap<>();
            for (MeterDef m : src.meters()) {
                keys.add(m.meterKey());
                kinds.put(m.meterKey(), m.kind());
            }
            for (Sku s : ext) {
                if (keys.contains(s.getMeterKey())) {
                    mine.add(s);
                    served.add(s.getId());
                }
            }
            if (!mine.isEmpty()) {
                collectSource(out, bp, at, src, mine, kinds, claims, da, clientNames);
            }
        }
        for (Sku s : ext) {
            if (!served.contains(s.getId())) {
                for (Claim c : claims) {
                    if (c.getSkuMapId() == s.getId()) {
                        out.quantities.add(ExternalQty.blocked(c.getHaloClientId(), clientNames.get(c.getHaloClientId()), s, null, null, new TreeSet<Long>(),
                                java.util.Collections.singletonList("no source is registered for meter " + s.getMeterKey())));
                    }
                }
            }
        }
        return out;
    }

    private static void collectSource(Result out, BillingPeriod bp, Instant at, BillingMeterSource src, List<Sku> mine, Map<String, MeterDef.Kind> kinds, List<Claim> claims, DomainAttribution da, Map<Long, String> names) {
        Map<Long, Sku> skuById = new LinkedHashMap<>();
        for (Sku s : mine) {
            skuById.put(s.getId(), s);
        }
        Map<Long, Set<Long>> claimedSkusByClient = new LinkedHashMap<>();
        for (Claim c : claims) {
            if (skuById.containsKey(c.getSkuMapId())) {
                claimedSkusByClient.computeIfAbsent(c.getHaloClientId(), k -> new LinkedHashSet<>()).add(c.getSkuMapId());
            }
        }
        Snapshot snap = null;
        String readError = null;
        try {
            snap = src.read(bp);
            out.sourcesRead.add(src.key());
        } catch (RuntimeException e) {
            readError = "source " + src.key() + " could not be read: " + e.getMessage();
        }
        String snapshotKey = snap == null ? null : snap.snapshotKey();
        // rows per client and meter
        Map<Long, Map<String, List<Row>>> rowsByClient = new LinkedHashMap<>();
        Map<Long, Set<Long>> domainsByClient = new LinkedHashMap<>();
        Map<Long, String> clientNames = new LinkedHashMap<>(names);
        Set<String> skuMeters = new LinkedHashSet<>();
        for (Sku s : mine) {
            skuMeters.add(s.getMeterKey());
        }
        if (snap != null) {
            for (Row r : snap.rows()) {
                if (!skuMeters.contains(r.meterKey())) {
                    out.metersWithoutSku.add(r.meterKey());
                    continue;
                }
                Optional<Resolution> res = da.resolve(r.domainId(), at);
                if (!res.isPresent()) {
                    out.unmappedDomains.merge(String.valueOf(r.domainId()), 1, Integer::sum);
                } else if (res.get().getServiceClass() == ServiceClass.INTERNAL) {
                    out.excludedRows.merge("class-internal", 1, Integer::sum);
                } else if (res.get().getServiceClass() == ServiceClass.MANAGED_SERVICE) {
                    out.excludedRows.merge("class-managed-service", 1, Integer::sum);
                } else if (!res.get().isBillable()) {
                    out.excludedRows.merge("not-billable", 1, Integer::sum);
                } else {
                    long client = res.get().getHaloClientId();
                    rowsByClient.computeIfAbsent(client, k -> new LinkedHashMap<>()).computeIfAbsent(r.meterKey(), k -> new ArrayList<>()).add(r);
                    domainsByClient.computeIfAbsent(client, k -> new TreeSet<>()).add(r.domainId());
                    clientNames.putIfAbsent(client, res.get().getRow().getHaloClientName());
                }
            }
        }
        Set<Long> clients = new LinkedHashSet<>(rowsByClient.keySet());
        clients.addAll(claimedSkusByClient.keySet());
        for (long client : clients) {
            Set<Long> domains = new TreeSet<>(domainsByClient.getOrDefault(client, new TreeSet<Long>()));
            domains.addAll(da.domainsOf(client, at));
            List<String> reasons = new ArrayList<>();
            if (readError != null) {
                reasons.add(readError);
            } else {
                for (long d : domains) {
                    Readiness rd;
                    try {
                        rd = src.ready(bp, d);
                    } catch (RuntimeException e) {
                        rd = Readiness.blocked("readiness of domain " + d + " could not be checked: " + e.getMessage());
                    }
                    if (!rd.isReady()) {
                        for (String why : rd.reasons()) {
                            reasons.add(why);
                        }
                    }
                }
            }
            String name = clientNames.get(client);
            Map<String, List<Row>> byMeter = rowsByClient.getOrDefault(client, new LinkedHashMap<String, List<Row>>());
            Set<Long> claimed = claimedSkusByClient.getOrDefault(client, new LinkedHashSet<Long>());
            for (Sku s : mine) {
                List<Row> rows = byMeter.get(s.getMeterKey());
                boolean has = rows != null && !rows.isEmpty();
                if (!has && !claimed.contains(s.getId())) {
                    continue;
                }
                boolean quantityOnly = s.getModel() != Sku.Model.PRICED;
                MeterDef.Kind kind = kinds.get(s.getMeterKey());
                List<String> mine1 = new ArrayList<>(reasons);
                if (quantityOnly != (kind == MeterDef.Kind.QUANTITY)) {
                    mine1.add("meter " + s.getMeterKey() + " of source " + src.key() + " is " + kind + ": it needs an EXTERNAL SKU of model " + (kind == MeterDef.Kind.QUANTITY ? "subscription" : "priced"));
                } else if (has && !quantityOnly) {
                    for (Row r : rows) {
                        if (r.unitPriceEx() == null) {
                            mine1.add("source " + src.key() + " returned a row of PRICED meter " + s.getMeterKey() + " without a unit price");
                            break;
                        }
                    }
                }
                if (!mine1.isEmpty()) {
                    out.quantities.add(ExternalQty.blocked(client, name, s, src.key(), snapshotKey, domains, new ArrayList<>(new LinkedHashSet<>(mine1))));
                } else if (quantityOnly) {
                    out.quantities.add(ExternalQty.readyQuantity(client, name, s, src.key(), snapshotKey, domains, has ? sumQuantity(rows) : BigDecimal.ZERO));
                } else if (!has) {
                    out.quantities.add(ExternalQty.ready(client, name, s, src.key(), snapshotKey, domains, BigDecimal.ZERO, BigDecimal.ZERO, "no charges this period"));
                } else {
                    out.quantities.add(combine(client, name, s, src.key(), snapshotKey, domains, rows));
                }
            }
        }
    }

    /** A QUANTITY meter's rows of one client, summed; prices and descriptions are ignored. */
    static BigDecimal sumQuantity(List<Row> rows) {
        BigDecimal qty = BigDecimal.ZERO;
        for (Row r : rows) {
            qty = qty.add(r.quantity());
        }
        return qty;
    }

    /**
     * Domains of one client are summed. Equal unit prices keep the price and add the quantities; different prices become quantity 1 at the total, so
     * the line amount is exact either way. A line with a single row carries the source's description unchanged.
     */
    static ExternalQty combine(long client, String name, Sku sku, String sourceKey, String snapshotKey, Set<Long> domains, List<Row> rows) {
        BigDecimal qty = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal price = rows.get(0).unitPriceEx();
        boolean same = true;
        Set<String> descs = new LinkedHashSet<>();
        for (Row r : rows) {
            qty = qty.add(r.quantity());
            total = total.add(r.quantity().multiply(r.unitPriceEx()));
            if (r.unitPriceEx().compareTo(price) != 0) {
                same = false;
            }
            if (r.description() != null && !r.description().isEmpty()) {
                descs.add(r.description());
            }
        }
        String desc = descs.isEmpty() ? null : String.join("; ", descs);
        if (same) {
            return ExternalQty.ready(client, name, sku, sourceKey, snapshotKey, domains, qty, price.setScale(PRICE_SCALE, RoundingMode.HALF_UP), desc);
        }
        return ExternalQty.ready(client, name, sku, sourceKey, snapshotKey, domains, BigDecimal.ONE, total.setScale(PRICE_SCALE, RoundingMode.HALF_UP), desc);
    }
}
