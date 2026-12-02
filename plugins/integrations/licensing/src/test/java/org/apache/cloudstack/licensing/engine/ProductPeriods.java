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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.licensing.catalogue.Product;

/** Test helper in core's package: builds a {@link UsageManager.ProductPeriod} (its constructor is package-private) from real {@link UnitRow}s through {@link PeriodQuantities}. */
public final class ProductPeriods {
    private ProductPeriods() {
    }

    public static UsageManager.ProductPeriod of(Product p, List<UnitRow> rows, List<LocalDate> days) {
        Map<Long, PeriodQuantities.Result> res = PeriodQuantities.compute(rows, p.billingBasis, PeriodQuantities.Kind.BILL, days);
        return new UsageManager.ProductPeriod(p, p.billingBasis, res);
    }
}
