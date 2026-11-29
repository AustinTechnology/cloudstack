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
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ServiceClass;

/**
 * Turns the usage rows of a period, one GMT day at a time, into per-resource detail rows and per-client daily quantities (DESIGN section 7.2).
 * Every row is attributed with the mapping valid at 00:00 GMT of its day, so a mid-month ownership change moves only the days after it.
 * Nothing is dropped silently: usage the rules exclude keeps a detail row with the reason, and usage of mapped customers that no SKU covers is
 * counted. Not thread-safe.
 */
public class Aggregator {
    private static final MathContext MC = new MathContext(12, RoundingMode.HALF_UP);

    public static final String UNMAPPED = "unmapped";
    public static final String CLASS_INTERNAL = "class:internal";
    public static final String CLASS_MANAGED = "class:managed-service";
    public static final String NOT_BILLABLE = "not-billable";
    public static final String INCOMPLETE_USAGE = "incomplete:cpu-memory";
    private static final BigDecimal INCOMPLETE = new BigDecimal("-1");

    /** Usage that no mapping row covers, summed per domain so an operator can act on it. */
    public static class UnmappedBucket {
        private final String domainUuid;
        private final Map<String, BigDecimal> unitDays = new TreeMap<>();
        private final Set<String> resources = new HashSet<>();

        UnmappedBucket(String domainUuid) {
            this.domainUuid = domainUuid;
        }

        public String getDomainUuid() {
            return domainUuid;
        }

        /** SKU name to the sum of its daily quantities over the period. */
        public Map<String, BigDecimal> getUnitDays() {
            return unitDays;
        }

        public int getResourceCount() {
            return resources.size();
        }
    }

    private final Period period;
    private final List<Sku> skus;
    private final Attribution attribution;
    private final Map<String, Map<LocalDate, BigDecimal>> daily = new LinkedHashMap<>();
    private final Map<String, String> clientNames = new LinkedHashMap<>();
    private final Map<String, Set<Long>> pins = new LinkedHashMap<>();
    private final Map<String, UnmappedBucket> unmapped = new TreeMap<>();
    private final Map<Integer, Long> unskuedTypes = new TreeMap<>();
    private final Map<String, BigDecimal> excludedUnitDays = new TreeMap<>();
    private long rowsRead;
    private long rowsOnSystemVmIds;
    private final Map<String, UnmappedBucket> incomplete = new TreeMap<>();

    public Aggregator(Period period, List<Sku> skus, Attribution attribution) {
        this.period = period;
        this.skus = skus;
        this.attribution = attribution;
    }

    private static String key(long client, long sku) {
        return client + ":" + sku;
    }

    /** Adds the rows of one GMT usage day and returns the detail rows they produced. Rows dated outside the period or the day are refused. */
    public List<DetailRow> addDay(LocalDate day, List<UsageRow> rows) {
        if (day.isBefore(period.firstDay()) || day.isAfter(period.lastDay())) {
            throw new IllegalArgumentException("usage day " + day + " is outside period " + period.id());
        }
        // sum rows of one resource for the day and SKU
        Map<String, DetailAcc> acc = new LinkedHashMap<>();
        for (UsageRow r : rows) {
            if (!r.day().equals(day)) {
                throw new IllegalArgumentException("usage row starting " + r.getStart() + " is on GMT day " + r.day() + ", not " + day);
            }
            rowsRead++;
            if (r.isVmIdUnreliable()) {
                rowsOnSystemVmIds++;
            }
            boolean fed = false;
            for (Sku s : skus) {
                if (!s.appliesOn(day)) {
                    continue;
                }
                BigDecimal q = Meters.isIncomplete(s, r) ? INCOMPLETE : Meters.quantity(s, r);
                if (q == null) {
                    continue;
                }
                fed = true;
                // the key holds everything attribution depends on: one resource id can show up under several owners (system VM ids on usage records)
                String k = r.getResourceType() + "|" + r.getResourceUuid() + "|" + r.getDomainId() + "|" + r.getProjectUuid() + "|" + s.getId() + "|" + (q == INCOMPLETE);
                DetailAcc a = acc.get(k);
                if (a == null) {
                    a = new DetailAcc(r, s);
                    a.incomplete = q == INCOMPLETE;
                    acc.put(k, a);
                }
                if (q != INCOMPLETE) {
                    a.qty = a.qty.add(q, MC);
                }
            }
            if (!fed) {
                unskuedTypes.merge(r.getUsageType(), 1L, Long::sum);
            }
        }
        List<DetailRow> out = new ArrayList<>();
        for (DetailAcc a : acc.values()) {
            Optional<Resolution> res = attribution.resolve(a.row, day);
            String reason;
            Resolution rr = res.orElse(null);
            if (a.incomplete) {
                reason = INCOMPLETE_USAGE;
            } else if (rr == null) {
                reason = UNMAPPED;
            } else if (rr.getServiceClass() == ServiceClass.INTERNAL) {
                reason = CLASS_INTERNAL;
            } else if (rr.getServiceClass() == ServiceClass.MANAGED_SERVICE) {
                reason = CLASS_MANAGED;
            } else if (!rr.isBillable()) {
                reason = NOT_BILLABLE;
            } else {
                reason = null;
            }
            out.add(new DetailRow(day, rr == null ? null : rr.getMappingId(), rr == null ? null : rr.getHaloClientId(), a.row.getResourceType(), a.row.getResourceUuid(),
                    a.row.getResourceName(), a.row.getDomainUuid(), a.sku.getId(), a.qty, reason));
            if (INCOMPLETE_USAGE.equals(reason)) {
                UnmappedBucket b = incomplete.computeIfAbsent(String.valueOf(a.row.getDomainUuid()), UnmappedBucket::new);
                b.unitDays.merge(a.sku.getName(), BigDecimal.ONE, (x, y) -> x.add(y));
                b.resources.add(a.row.getResourceType() + ":" + a.row.getResourceUuid());
            } else if (reason == null) {
                String ck = key(rr.getHaloClientId(), a.sku.getId());
                daily.computeIfAbsent(ck, x -> new TreeMap<>()).merge(day, a.qty, (x, y) -> x.add(y, MC));
                clientNames.putIfAbsent(ck, rr.getRow().getHaloClientName());
                if (day.equals(period.lastDay()) && rr.getHaloRecurringInvoiceId() != null) {
                    pins.computeIfAbsent(ck, x -> new HashSet<>()).add(rr.getHaloRecurringInvoiceId());
                }
            } else if (UNMAPPED.equals(reason)) {
                UnmappedBucket b = unmapped.computeIfAbsent(String.valueOf(a.row.getDomainUuid()), UnmappedBucket::new);
                b.unitDays.merge(a.sku.getName(), a.qty, (x, y) -> x.add(y, MC));
                b.resources.add(a.row.getResourceType() + ":" + a.row.getResourceUuid());
            } else {
                excludedUnitDays.merge(reason, a.qty, (x, y) -> x.add(y, MC));
            }
        }
        return out;
    }

    /** One entry per client and SKU that had billed usage on at least one day. Call after every day was added. */
    public List<ClientSkuQty> clientQuantities() {
        List<ClientSkuQty> out = new ArrayList<>();
        BigDecimal days = BigDecimal.valueOf(period.days());
        for (Map.Entry<String, Map<LocalDate, BigDecimal>> e : daily.entrySet()) {
            String[] p = e.getKey().split(":");
            long client = Long.parseLong(p[0]);
            Sku sku = skuById(Long.parseLong(p[1]));
            Map<LocalDate, BigDecimal> d = e.getValue();
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal v : d.values()) {
                sum = sum.add(v, MC);
            }
            BigDecimal last = d.getOrDefault(period.lastDay(), BigDecimal.ZERO);
            out.add(new ClientSkuQty(client, clientNames.get(e.getKey()), sku, last, sum.divide(days, MC), pins.getOrDefault(e.getKey(), java.util.Collections.emptySet())));
        }
        return out;
    }

    private Sku skuById(long id) {
        for (Sku s : skus) {
            if (s.getId() == id) {
                return s;
            }
        }
        throw new IllegalStateException("SKU " + id + " vanished during the run");
    }

    public Map<String, UnmappedBucket> getUnmapped() {
        return unmapped;
    }

    /** Usage types that no SKU consumed, with row counts (information: not every usage type is billable). */
    public Map<Integer, Long> getUnskuedTypes() {
        return unskuedTypes;
    }

    /** Quantity-days excluded by class or billable flag, per reason. */
    public Map<String, BigDecimal> getExcludedUnitDays() {
        return excludedUnitDays;
    }

    /** Usage rows of VMs without CPU or memory values, per domain: SKU names with the number of resource-days that could not be counted. */
    public Map<String, UnmappedBucket> getIncomplete() {
        return incomplete;
    }

    /** Rows whose VM id is a system VM's: counted for the data-quality exceptions. */
    public long getRowsOnSystemVmIds() {
        return rowsOnSystemVmIds;
    }

    public long getRowsRead() {
        return rowsRead;
    }

    private static final class DetailAcc {
        final UsageRow row;
        final Sku sku;
        BigDecimal qty = BigDecimal.ZERO;
        boolean incomplete;

        DetailAcc(UsageRow row, Sku sku) {
            this.row = row;
            this.sku = sku;
        }
    }
}
