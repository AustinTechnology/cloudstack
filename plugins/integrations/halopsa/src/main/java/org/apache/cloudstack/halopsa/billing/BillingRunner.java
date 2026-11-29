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
package org.apache.cloudstack.halopsa.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.billing.engine.Attribution;
import org.apache.cloudstack.halopsa.billing.engine.Correction;
import org.apache.cloudstack.halopsa.billing.engine.DomainAttribution;
import org.apache.cloudstack.halopsa.billing.engine.LinePlanner;
import org.apache.cloudstack.halopsa.billing.engine.Period;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine;
import org.apache.cloudstack.halopsa.billing.engine.PreviewBuilder;
import org.apache.cloudstack.halopsa.billing.engine.RiSnapshot;
import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Builds the preview of a run: reads usage, the claims and the Halo recurring invoices, and stores detail rows, lines and totals. Reads only. */
public class BillingRunner {
    private static final Logger LOG = LogManager.getLogger(BillingRunner.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HaloClient halo;
    private final Attribution attribution;
    private final HistoryService history;
    private final HaloAlerts alerts;
    private final HaloMetrics metrics;
    private final BillingMeterRegistry registry;
    private final DomainAttribution domains;

    public BillingRunner(HaloClient halo, Attribution attribution, HistoryService history, HaloAlerts alerts, HaloMetrics metrics, BillingMeterRegistry registry, DomainAttribution domains) {
        this.registry = registry;
        this.domains = domains;
        this.halo = halo;
        this.attribution = attribution;
        this.history = history;
        this.alerts = alerts;
        this.metrics = metrics;
    }

    /** Recurring invoices of every client, with lines, read fresh. An incomplete read fails the run: the plugin never acts on absence. */
    List<RiSnapshot> readInvoices() {
        Map<String, String> params = new HashMap<>();
        params.put("includelines", "true");
        PagedResult pr = halo.page("RecurringInvoice", params, "invoices", 10, CallClass.POLL);
        if (pr.isIncomplete()) {
            throw new HaloApiException(0, "The recurring invoice list was read incompletely; the run is not built on a partial read");
        }
        List<RiSnapshot> out = new ArrayList<>();
        for (JsonNode n : pr.getRows()) {
            out.add(RiSnapshot.parse(n));
        }
        return out;
    }

    /** For an invoice generated after the period closed, whether it was already sent (the quantity can then no longer reach it). */
    void checkSentInvoices(List<RiSnapshot> ris, Period period) {
        for (RiSnapshot r : ris) {
            if (r.getMostRecentInvoiceId() > 0 && r.getLastCreated() != null && !r.getLastCreated().isBefore(period.endUtc())) {
                JsonNode inv = halo.getById("Invoice", r.getMostRecentInvoiceId(), null, CallClass.POLL);
                if (inv != null) {
                    String sent = inv.path("datesent").asText("");
                    r.setLatestInvoiceSent(!sent.isEmpty() && !sent.startsWith("1899"));
                }
            }
        }
    }

    /** Runs the whole preview build. Never throws: a failure is stored on the run. */
    public void collect(long runId, Period period, boolean correction, Long baseRunId, Long userId, Instant now) {
        String uuid = BillingStore.run(runId).str("uuid");
        try {
            List<Sku> skus = BillingStore.skus(true);
            if (skus.isEmpty()) {
                throw new IllegalStateException("No enabled SKU map entry: nothing to compute");
            }
            List<RiSnapshot> ris = readInvoices();
            checkSentInvoices(ris, period);
            Map<Long, List<RiSnapshot>> byClient = new HashMap<>();
            for (RiSnapshot r : ris) {
                byClient.computeIfAbsent(r.getClientId(), k -> new ArrayList<>()).add(r);
            }
            Map<Long, String> names = new HashMap<>();
            for (Row r : HaloDb.query("SELECT halo_client_id, name FROM cloud.halo_client_cache")) {
                names.put(r.lng("halo_client_id"), r.str("name"));
            }
            LinePlanner.Input in = new LinePlanner.Input().now(now).claims(BillingStore.openClaims()).invoicesByClient(byClient).lastWrittenByClaim(BillingStore.lastWrittenByClaim())
                    .lastWrittenPriceByClaim(BillingStore.lastWrittenPriceByClaim()).clientNames(names);
            List<Sku> usageSkus = new ArrayList<>();
            for (Sku s : skus) {
                if (!s.isExternal()) {
                    usageSkus.add(s);
                }
            }
            UsageReader reader = new UsageReader(usageSkus);
            // a correction run never reads the sources (reading stores a snapshot) and never produces EXTERNAL lines: the source corrects by true-up (DESIGN 6.8)
            PreviewBuilder.Result res = PreviewBuilder.build(period, skus, reader::readDay, attribution, rows -> BillingStore.insertDetails(runId, rows), in,
                    correction ? Collections.<BillingMeterSource>emptyList() : registry.sources(), correction ? null : domains);
            List<PlannedLine> lines = res.getLines();
            if (correction) {
                lines = Correction.diff(appliedOf(baseRunId), res.getQuantities(), names);
                long refused = skus.stream().filter(Sku::isExternal).count();
                if (refused > 0) {
                    res.getTotals().put("externalRefused", refused + " EXTERNAL SKU(s) are not corrected: the source corrects by true-up in the next open period");
                }
            }
            BillingStore.insertLines(runId, lines);
            BillingStore.setTotals(runId, MAPPER.writeValueAsString(res.getTotals()));
            BillingStore.setRunState(runId, "preview", null);
            int unmapped = res.getAggregator().getUnmapped().values().stream().mapToInt(b -> b.getResourceCount()).sum();
            metrics.gauge("halopsa_billing_unmapped_resources", unmapped);
            metrics.counter("halopsa_billing_runs_total", 1, "outcome", "preview");
            history.record("BillingRun", uuid, Feature.BILLING, "Billing", "Preview built for " + period.id() + ": " + lines.size() + " lines, " + unmapped + " unmapped resources", userId, null);
            alerts.raiseOnTransition("halopsa.billing.awaiting.approval", HaloAlerts.State.FAULT, "HaloPSA billing run awaiting approval",
                    "The " + period.id() + " billing run " + uuid + " has a preview waiting for approval");
        } catch (Exception e) {
            LOG.warn("Billing run {} failed: {}", uuid, e.getMessage(), e);
            BillingStore.setRunState(runId, "failed", e.getClass().getSimpleName() + ": " + e.getMessage());
            metrics.counter("halopsa_billing_runs_total", 1, "outcome", "failed");
            history.record("BillingRun", uuid, Feature.BILLING, "Billing", "Run failed: " + e.getMessage(), userId, null);
        }
    }

    private static List<Correction.Applied> appliedOf(Long baseRunId) {
        List<Correction.Applied> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT id, halo_client_id, sku_map_id, halo_item_id, proposed_qty FROM cloud.halo_billing_line WHERE run_id = ? AND state = 'applied' "
                + "AND line_kind IN ('quantity','metered')", baseRunId)) {
            out.add(new Correction.Applied(r.lng("id", 0), r.lng("halo_client_id", 0), r.lng("sku_map_id", 0), r.lng("halo_item_id", 0), (BigDecimal) r.get("proposed_qty")));
        }
        return out;
    }
}
