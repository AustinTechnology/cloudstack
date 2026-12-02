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
import java.util.List;

import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.engine.ProductPeriods;
import org.apache.cloudstack.licensing.engine.UnitRow;
import org.apache.cloudstack.licensing.engine.UsageManager.ProductPeriod;

/** January 2027 fixtures for the billing tests. */
final class BillingTestData {
    static final List<LocalDate> DAYS = PeriodQuantities.days(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-02-01"));

    private BillingTestData() {
    }

    static Product product(String key, String meter, int divisor, boolean billable, String billingBasis) {
        Product p = new Product();
        p.key = key;
        p.name = key + " name";
        p.billable = billable;
        p.meterKey = meter;
        p.meterDivisor = divisor;
        p.billingBasis = billingBasis;
        p.validFrom = LocalDate.parse("2026-01-01");
        return p;
    }

    /** One unit per entry of {@code qtyByUnit} in the domain, present on every day of the month with the quantity. */
    static ProductPeriod period(Product p, long domain, double... qtyByUnit) {
        List<UnitRow> rows = new ArrayList<>();
        for (int u = 0; u < qtyByUnit.length; u++) {
            for (LocalDate d : DAYS) {
                rows.add(UnitRow.of(d.toString(), p.key, domain, UnitRow.VM, u + 1, qtyByUnit[u], qtyByUnit[u]));
            }
        }
        return ProductPeriods.of(p, rows, DAYS);
    }

    /** A directory-counted product with no count on the first {@code noCountDays} days. */
    static ProductPeriod noCount(Product p, long domain, int noCountDays) {
        List<UnitRow> rows = new ArrayList<>();
        for (LocalDate d : DAYS) {
            UnitRow r = UnitRow.of(d.toString(), p.key, domain, UnitRow.SOURCE, 1, 5, 5);
            if (d.getDayOfMonth() <= noCountDays) {
                r.exception("no_count", "no directory count");
            }
            rows.add(r);
        }
        return ProductPeriods.of(p, rows, DAYS);
    }
}
