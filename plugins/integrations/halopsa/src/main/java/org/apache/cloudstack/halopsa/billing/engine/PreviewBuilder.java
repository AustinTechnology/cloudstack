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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The whole computation of a run, minus input and output: usage days in, planned lines and totals out. The management server and the offline
 * preview harness both call it, so a preview made from exported production data runs the production code.
 */
public final class PreviewBuilder {
    private PreviewBuilder() {
    }

    /** Result of one computation. */
    public static class Result {
        private final Aggregator aggregator;
        private final List<ClientSkuQty> quantities;
        private final List<PlannedLine> lines;
        private final Map<String, Object> totals;

        Result(Aggregator aggregator, List<ClientSkuQty> quantities, List<PlannedLine> lines, Map<String, Object> totals) {
            this.aggregator = aggregator;
            this.quantities = quantities;
            this.lines = lines;
            this.totals = totals;
        }

        public Aggregator getAggregator() {
            return aggregator;
        }

        public List<ClientSkuQty> getQuantities() {
            return quantities;
        }

        public List<PlannedLine> getLines() {
            return lines;
        }

        /** Summary shown on the run: counts per line state, exclusions, unmapped usage (the exceptions). */
        public Map<String, Object> getTotals() {
            return totals;
        }
    }

    /**
     * @param days       the usage rows of one GMT day
     * @param detailSink receives the per-resource detail rows of each day as they are produced
     * @param in         claims, the Halo snapshot and the clock; its quantities are filled in here
     */
    public static Result build(Period period, List<Sku> skus, Function<LocalDate, List<UsageRow>> days, Attribution attribution, Consumer<List<DetailRow>> detailSink,
            LinePlanner.Input in) {
        Aggregator agg = new Aggregator(period, skus, attribution);
        for (LocalDate d = period.firstDay(); !d.isAfter(period.lastDay()); d = d.plusDays(1)) {
            List<DetailRow> rows = agg.addDay(d, days.apply(d));
            if (detailSink != null) {
                detailSink.accept(rows);
            }
        }
        List<ClientSkuQty> q = agg.clientQuantities();
        Map<Long, Sku> byId = new LinkedHashMap<>();
        for (Sku s : skus) {
            byId.put(s.getId(), s);
        }
        in.quantities(q).skusById(byId);
        List<PlannedLine> lines = LinePlanner.plan(in);
        return new Result(agg, q, lines, totals(period, agg, q, lines, in.invoicesByClientSize()));
    }

    static Map<String, Object> totals(Period period, Aggregator agg, List<ClientSkuQty> q, List<PlannedLine> lines, int invoices) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("period", period.id());
        t.put("servicePeriod", period.describe());
        t.put("usageRowsRead", agg.getRowsRead());
        t.put("clientsWithUsage", q.stream().map(ClientSkuQty::getHaloClientId).distinct().count());
        t.put("recurringInvoicesRead", invoices);
        Map<String, Integer> states = new TreeMap<>();
        int changed = 0;
        BigDecimal valueDelta = BigDecimal.ZERO;
        for (PlannedLine l : lines) {
            if (l.getKind() == PlannedLine.Kind.QUANTITY || l.getKind() == PlannedLine.Kind.METERED) {
                states.merge(l.getState().db(), 1, Integer::sum);
                if (l.getState() == PlannedLine.State.PLANNED) {
                    changed++;
                    if (l.getUnitPrice() != null && l.getHaloQty() != null && l.getProposedQty() != null) {
                        valueDelta = valueDelta.add(l.getProposedQty().subtract(l.getHaloQty()).multiply(l.getUnitPrice()));
                    }
                }
            } else {
                states.merge(l.getKind().name().toLowerCase(), 1, Integer::sum);
            }
        }
        t.put("lineStates", states);
        t.put("changedLines", changed);
        t.put("estimatedValueChangeExTax", valueDelta.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        List<Map<String, Object>> un = new ArrayList<>();
        for (Aggregator.UnmappedBucket b : agg.getUnmapped().values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("domain", b.getDomainUuid());
            m.put("resources", b.getResourceCount());
            Map<String, String> ud = new TreeMap<>();
            b.getUnitDays().forEach((k, v) -> ud.put(k, v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
            m.put("unitDays", ud);
            un.add(m);
        }
        t.put("unmapped", un);
        List<Map<String, Object>> inc = new ArrayList<>();
        for (Aggregator.UnmappedBucket b : agg.getIncomplete().values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("domain", b.getDomainUuid());
            m.put("resources", b.getResourceCount());
            Map<String, String> ud = new TreeMap<>();
            b.getUnitDays().forEach((k, v) -> ud.put(k, v.toPlainString()));
            m.put("resourceDays", ud);
            inc.add(m);
        }
        t.put("incompleteUsage", inc);
        t.put("usageRowsOnSystemVmIds", agg.getRowsOnSystemVmIds());
        Map<String, String> ex = new TreeMap<>();
        agg.getExcludedUnitDays().forEach((k, v) -> ex.put(k, v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
        t.put("excludedUnitDays", ex);
        t.put("usageTypesWithoutSku", agg.getUnskuedTypes());
        return t;
    }
}
