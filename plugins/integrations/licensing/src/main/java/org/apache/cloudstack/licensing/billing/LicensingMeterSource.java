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
package org.apache.cloudstack.licensing.billing;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;
import org.apache.cloudstack.licensing.billing.MeterQuantities.Qty;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.engine.UsageManager;
import org.apache.cloudstack.licensing.engine.UsageManager.ProductPeriod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Licensing as a HaloPSA external quantity source (DESIGN 9.2). Every meter is {@link MeterDef.Kind#QUANTITY}: Halo owns price and line text and HaloPSA
 * writes only the quantity. Quantities come from {@code UsageManager.periodResults(.., BILL, ..)}, the same function behind {@code listSplaUsage period= basis=bill}
 * and the parity script, so a bill never disagrees with what the usage screens show. Products without a billing basis are skipped by that function.
 */
public class LicensingMeterSource implements BillingMeterSource {
    private static final Logger LOG = LogManager.getLogger(LicensingMeterSource.class);
    public static final String KEY = "licensing";

    @Inject
    private UsageManager usage;
    @Inject
    private ProductStore products;
    @Inject
    private BillingStore store;
    @Inject
    private HistoryService history;

    @Override
    public String key() {
        return KEY;
    }

    /** Every {@code meter_key} of a billable product, once (the newest version's name). */
    @Override
    public List<MeterDef> meters() {
        Map<String, MeterDef> out = new LinkedHashMap<>();
        for (Product p : products.all()) {
            if (p.billable && p.meterKey != null) {
                MeterDef old = out.get(p.meterKey);
                if (old == null || p.state.equals("active")) {
                    out.put(p.meterKey, new MeterDef(p.meterKey, p.name, MeterDef.Kind.QUANTITY));
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Blocked until billing starts, the period's last GMT day is closed, and every directory-counted product has a count (or an override) on every day. */
    @Override
    public Readiness ready(BillingPeriod p, long domainId) {
        List<String> why = new ArrayList<>();
        String start = startKey();
        if (start == null || start.trim().isEmpty()) {
            why.add("licensing.billing.start is not set");
        } else if (p.key().compareTo(start.trim()) < 0) {
            why.add("period " + p.key() + " is before licensing.billing.start " + start.trim());
        }
        LocalDate last;
        try {
            last = UsageManager.periodDays(p.key())[1].minusDays(1);
        } catch (ServerApiException e) {
            why.add("Licensing cannot read the period key " + p.key());
            return Readiness.blocked(why);
        }
        if (!usage.dayClosed(last)) {
            why.add("the last day of the period (" + last + " GMT) is not closed in Licensing yet");
        }
        for (ProductPeriod pp : usage.periodResults(p.key(), PeriodQuantities.Kind.BILL, Collections.singleton(domainId), null)) {
            PeriodQuantities.Result r = pp.byDomain.get(domainId);
            if (r != null && r.daysNoCount > 0) {
                why.add(pp.product.name + ": " + r.daysNoCount + " day(s) without a directory count or override");
            }
        }
        return why.isEmpty() ? Readiness.ok() : Readiness.blocked(why);
    }

    /** All domains' quantities of the period, stored as a {@code previewed} snapshot; the same selection again is the same snapshot. */
    @Override
    public Snapshot read(BillingPeriod p) {
        List<Qty> qty = MeterQuantities.compute(usage.periodResults(p.key(), PeriodQuantities.Kind.BILL, null, null));
        String key = MeterQuantities.snapshotKey(p.key(), qty);
        store.save(p.key(), key, qty);
        List<Row> rows = new ArrayList<>();
        for (Qty q : qty) {
            rows.add(Row.quantity(q.domainId, q.meterKey, q.quantity));
        }
        LOG.debug("Licensing snapshot {}: {} row(s)", key, rows.size());
        return new Snapshot(key, rows);
    }

    /**
     * HaloPSA verified these domains' lines: mark their rows applied, which freezes the period's days (the report lane's FrozenPeriods reads it). Idempotent.
     * Throws when the snapshot was superseded or an applied row of the same domain and meter differs, so HaloPSA reports a conflict.
     */
    @Override
    public void applied(String snapshotKey, String runUuid, Set<Long> domainIds) {
        String period = MeterQuantities.periodOfKey(snapshotKey);
        if (period == null) {
            throw new CloudRuntimeException("Not a Licensing snapshot key: " + snapshotKey);
        }
        if (store.rowsOfKey(snapshotKey) == 0 && !MeterQuantities.isEmptyKey(period, snapshotKey)) {
            throw new CloudRuntimeException("Unknown Licensing snapshot " + snapshotKey + ": preview the period again");
        }
        int n;
        try {
            n = store.apply(period, snapshotKey, runUuid, domainIds);
        } catch (IllegalStateException e) {
            throw new CloudRuntimeException(e.getMessage(), e);
        }
        if (n > 0) {
            history.record("billsnapshot", snapshotKey, "SPLA.BILL.APPLIED", n + " row(s) of " + period + " applied by HaloPSA run " + runUuid + " for domains " + domainIds, null);
        }
    }

    @Override
    public boolean liveAllowed() {
        return Boolean.TRUE.equals(BillingConfig.Live.value());
    }

    /** Seam for tests: ConfigKey.value() needs a depot. */
    String startKey() {
        return BillingConfig.Start.value();
    }
}
