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
import java.util.ArrayList;
import java.util.List;

/** One {@code spla_unit_day} row: the quantity of one unit (VM, host, assignment, directory source, or an implied top-up) of one product on one GMT day. */
public final class UnitRow {
    public static final String VM = "vm";
    public static final String HOST = "host";
    public static final String ASSIGNMENT = "assignment";
    public static final String SOURCE = "source";
    public static final String IMPLIED = "implied";

    public LocalDate day;
    public String productKey;
    public int productVersion;
    /** Null for Austin-level rows (hosts). */
    public Long domainId;
    public String unitKind;
    public long unitId;
    public String unitLabel;
    public BigDecimal quantity = BigDecimal.ZERO;
    public BigDecimal reportQty = BigDecimal.ZERO;
    public BigDecimal billQty = BigDecimal.ZERO;
    public final List<String[]> exceptions = new ArrayList<>();
    public String detailJson;

    public UnitRow() {
    }

    public UnitRow(LocalDate day, String productKey, int productVersion, Long domainId, String unitKind, long unitId, String unitLabel) {
        this.day = day;
        this.productKey = productKey;
        this.productVersion = productVersion;
        this.domainId = domainId;
        this.unitKind = unitKind;
        this.unitId = unitId;
        this.unitLabel = unitLabel;
    }

    public UnitRow qty(BigDecimal q, BigDecimal report, BigDecimal bill) {
        this.quantity = q;
        this.reportQty = report;
        this.billQty = bill;
        return this;
    }

    public UnitRow exception(String code, String detail) {
        exceptions.add(new String[] {code, detail});
        return this;
    }

    public boolean hasException(String code) {
        for (String[] e : exceptions) {
            if (e[0].equals(code)) {
                return true;
            }
        }
        return false;
    }

    /** Test helper: a plain row. */
    public static UnitRow of(String day, String product, Long domain, String kind, long unitId, double report, double bill) {
        UnitRow r = new UnitRow(LocalDate.parse(day), product, 1, domain, kind, unitId, kind + unitId);
        r.qty(BigDecimal.valueOf(report), BigDecimal.valueOf(report), BigDecimal.valueOf(bill));
        return r;
    }
}
