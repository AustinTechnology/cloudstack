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
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;

/** Reads of the counts (DESIGN 7): the daily rows, and a period through {@link PeriodQuantities}. Read-only: nothing here creates a snapshot. */
public class UsageManager {
    @Inject
    private DayEvaluator evaluator;
    @Inject
    private ProductStore products;

    /** One line of {@code listSplaUsage}: a day (when {@code day} is set) or a period total. */
    public static final class UsageRow {
        public String day;
        /** Null for the Austin-level total or Austin-level rows (hosts). */
        public Long domainId;
        public String productKey;
        public String productName;
        public int version;
        public BigDecimal quantity;
        public BigDecimal reportQty;
        public BigDecimal billQty;
        public int units;
        public String exceptions;
        public String basis;
        public String period;
    }

    /** A GMT calendar month from a Halo period key {@code halo:YYYY-MM}: {@code [first day, first day of next month)}. */
    public static LocalDate[] periodDays(String periodKey) {
        if (periodKey == null || !periodKey.matches("halo:\\d{4}-\\d{2}")) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "period must look like halo:2026-12");
        }
        YearMonth ym = YearMonth.parse(periodKey.substring("halo:".length()));
        return new LocalDate[] {ym.atDay(1), ym.plusMonths(1).atDay(1)};
    }

    /** Daily domain rows. {@code domainIds} null means every domain (admin) and adds the Austin-level host rows. */
    public List<UsageRow> daily(Set<Long> domainIds, String productKey, LocalDate from, LocalDate to) {
        Map<String, String> names = productNames();
        List<UsageRow> out = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT day, domain_id, product_key, product_version, quantity, unit_count, report_qty, bill_qty, exceptions_json "
                + "FROM cloud.spla_domain_day WHERE day >= ? AND day <= ?");
        List<Object> p = new ArrayList<>();
        p.add(from);
        p.add(to);
        if (productKey != null) {
            sql.append(" AND product_key = ?");
            p.add(productKey);
        }
        if (domainIds != null) {
            if (domainIds.isEmpty()) {
                return out;
            }
            sql.append(" AND domain_id IN (");
            boolean first = true;
            for (Long d : domainIds) {
                sql.append(first ? "?" : ",?");
                first = false;
                p.add(d);
            }
            sql.append(")");
        }
        sql.append(" ORDER BY day DESC, domain_id, product_key LIMIT 5000");
        for (Row r : LicensingDb.query(sql.toString(), p.toArray())) {
            UsageRow u = new UsageRow();
            u.day = r.date("day").toString();
            u.domainId = r.lng("domain_id");
            u.productKey = r.str("product_key");
            u.productName = names.get(u.productKey);
            u.version = r.integer("product_version", 1);
            u.quantity = r.dec("quantity");
            u.reportQty = r.dec("report_qty");
            u.billQty = r.dec("bill_qty");
            u.units = r.integer("unit_count", 0);
            u.exceptions = r.str("exceptions_json");
            out.add(u);
        }
        if (domainIds == null) {
            StringBuilder h = new StringBuilder("SELECT day, product_key, product_version, SUM(quantity) AS quantity, COUNT(*) AS units, SUM(report_qty) AS report_qty, SUM(bill_qty) AS bill_qty "
                    + "FROM cloud.spla_unit_day WHERE domain_id IS NULL AND day >= ? AND day <= ?");
            List<Object> hp = new ArrayList<>();
            hp.add(from);
            hp.add(to);
            if (productKey != null) {
                h.append(" AND product_key = ?");
                hp.add(productKey);
            }
            h.append(" GROUP BY day, product_key, product_version ORDER BY day DESC, product_key LIMIT 5000");
            for (Row r : LicensingDb.query(h.toString(), hp.toArray())) {
                UsageRow u = new UsageRow();
                u.day = r.date("day").toString();
                u.productKey = r.str("product_key");
                u.productName = names.get(u.productKey);
                u.version = r.integer("product_version", 1);
                u.quantity = r.dec("quantity");
                u.reportQty = r.dec("report_qty");
                u.billQty = r.dec("bill_qty");
                u.units = r.integer("units", 0);
                out.add(u);
            }
        }
        return out;
    }

    /** A product's period quantities per domain (key {@link PeriodQuantities#AUSTIN} for the Austin-level total) under the basis it applies to the period. */
    public static final class ProductPeriod {
        public final Product product;
        public final String basis;
        public final Map<Long, PeriodQuantities.Result> byDomain;

        ProductPeriod(Product product, String basis, Map<Long, PeriodQuantities.Result> byDomain) {
            this.product = product;
            this.basis = basis;
            this.byDomain = byDomain;
        }
    }

    /**
     * The one entry point for period quantities: the report lane, the billing lane (its {@code read()} and the parity script) and {@code listSplaUsage period=}
     * all call it. Each product applies its own report or billing basis; the version in force at the period's end decides it, and a product without a billing
     * basis is skipped for a bill. {@code domainIds} null reads every domain (and adds the Austin-level total). Read only: nothing here writes a snapshot.
     */
    public List<ProductPeriod> periodResults(String periodKey, PeriodQuantities.Kind kind, Set<Long> domainIds, String productKey) {
        LocalDate[] range = periodDays(periodKey);
        List<LocalDate> days = PeriodQuantities.days(range[0], range[1]);
        LocalDate last = days.get(days.size() - 1);
        Map<String, Product> byKey = new LinkedHashMap<>();
        for (Product p : products.all()) {
            if (p.validFrom.isAfter(last) || (p.validTo != null && !p.validTo.isAfter(range[0]))) {
                continue;
            }
            Product cur = byKey.get(p.key);
            if (cur == null || p.inForceOn(last) || (cur.version < p.version && !cur.inForceOn(last))) {
                byKey.put(p.key, p);
            }
        }
        List<ProductPeriod> out = new ArrayList<>();
        for (Product p : byKey.values()) {
            if (productKey != null && !productKey.equals(p.key)) {
                continue;
            }
            String basis = PeriodQuantities.basisOf(p, kind);
            if (basis == null) {
                continue;
            }
            List<UnitRow> rows = evaluator.loadUnitRows(p.key, range[0], last, domainIds);
            if (rows.isEmpty()) {
                continue;
            }
            Map<Long, PeriodQuantities.Result> res = PeriodQuantities.compute(rows, basis, kind, days);
            if (domainIds != null) {
                res.remove(PeriodQuantities.AUSTIN);
            }
            out.add(new ProductPeriod(p, basis, res));
        }
        return out;
    }

    /** True when the GMT day is closed and its final evaluation is in (what the report's and billing's "ready" rule asks of a period's last day). */
    public boolean dayClosed(LocalDate day) {
        Row r = LicensingDb.queryOne("SELECT closed FROM cloud.spla_day WHERE day = ?", day);
        return r != null && r.bool("closed");
    }

    /** {@link #periodResults} as display rows. */
    public List<UsageRow> period(String periodKey, PeriodQuantities.Kind kind, Set<Long> domainIds, String productKey) {
        List<UsageRow> out = new ArrayList<>();
        for (ProductPeriod pp : periodResults(periodKey, kind, domainIds, productKey)) {
            for (Map.Entry<Long, PeriodQuantities.Result> e : pp.byDomain.entrySet()) {
                UsageRow u = new UsageRow();
                u.domainId = e.getKey() == PeriodQuantities.AUSTIN ? null : e.getKey();
                u.productKey = pp.product.key;
                u.productName = pp.product.name;
                u.version = pp.product.version;
                u.basis = pp.basis;
                u.period = periodKey;
                u.quantity = e.getValue().quantity;
                u.reportQty = kind == PeriodQuantities.Kind.REPORT ? e.getValue().quantity : null;
                u.billQty = kind == PeriodQuantities.Kind.BILL ? e.getValue().quantity : null;
                u.units = e.getValue().units;
                u.exceptions = e.getValue().exceptionCodes.isEmpty() ? null : String.join(",", e.getValue().exceptionCodes);
                out.add(u);
            }
        }
        return out;
    }

    private Map<String, String> productNames() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Product p : products.all()) {
            m.put(p.key, p.name);
        }
        return m;
    }
}
