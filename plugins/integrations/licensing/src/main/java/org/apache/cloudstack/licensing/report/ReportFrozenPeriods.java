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
package org.apache.cloudstack.licensing.report;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.spi.FrozenPeriods;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The one {@link FrozenPeriods} bean (DESIGN 5.1). A period is frozen when its report is final or a bill snapshot for it is applied. The billing lane owns
 * {@code spla_bill_snapshot} (period_key, meter_key, state previewed/applied/superseded); this class only reads it, and treats a missing table as "no bill
 * freeze" so the report lane runs when billing is not installed. A table that exists but cannot be read is an error, never "not frozen".
 */
public class ReportFrozenPeriods implements FrozenPeriods {
    private static final Logger LOG = LogManager.getLogger(ReportFrozenPeriods.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final String FINAL_FOR_PERIOD = "SELECT 1 AS x FROM cloud.spla_report WHERE period_key = ? AND state = 'final' LIMIT 1";
    static final String FINAL_VERSIONS = "SELECT period_key, catalogue_versions_json FROM cloud.spla_report WHERE state = 'final'";
    static final String BILL_TABLE = "SELECT COUNT(*) AS n FROM information_schema.TABLES WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME = 'spla_bill_snapshot'";
    static final String BILL_APPLIED = "SELECT 1 AS x FROM cloud.spla_bill_snapshot WHERE period_key = ? AND state = 'applied' LIMIT 1";
    static final String PRODUCT_WINDOW = "SELECT meter_key, valid_from, valid_to FROM cloud.spla_product WHERE product_key = ? AND version = ?";
    static final String BILL_PERIODS_OF_METER = "SELECT DISTINCT period_key FROM cloud.spla_bill_snapshot WHERE meter_key = ? AND state = 'applied'";

    private volatile boolean billTableSeen;

    /** The Halo period key of the GMT month holding the day. */
    public static String periodOf(LocalDate day) {
        return String.format("halo:%04d-%02d", day.getYear(), day.getMonthValue());
    }

    @Override
    public String frozenPeriodFor(LocalDate day) {
        String key = periodOf(day);
        if (LicensingDb.queryOne(FINAL_FOR_PERIOD, key) != null) {
            return key;
        }
        if (billTable() && LicensingDb.queryOne(BILL_APPLIED, key) != null) {
            return key;
        }
        return null;
    }

    @Override
    public boolean productVersionFrozen(String productKey, int version) {
        for (Row r : LicensingDb.query(FINAL_VERSIONS)) {
            if (usesVersion(r.str("catalogue_versions_json"), productKey, version)) {
                return true;
            }
        }
        try {
            return billTable() && billUsesVersion(productKey, version);
        } catch (RuntimeException e) {
            // A product list must not fail because the billing table changed shape; the period guard above still fails closed.
            LOG.warn("Could not read the bill snapshots for {} v{}: {}", productKey, version, e.getMessage());
            return false;
        }
    }

    static boolean usesVersion(String versionsJson, String productKey, int version) {
        if (versionsJson == null) {
            return false;
        }
        try {
            JsonNode n = MAPPER.readTree(versionsJson).get(productKey);
            return n != null && n.asInt() == version;
        } catch (IOException e) {
            LOG.warn("Unreadable catalogue_versions_json on a final report: {}", e.getMessage());
            return false;
        }
    }

    private boolean billUsesVersion(String productKey, int version) {
        Row p = LicensingDb.queryOne(PRODUCT_WINDOW, productKey, version);
        if (p == null || p.str("meter_key") == null) {
            return false;
        }
        LocalDate from = p.date("valid_from");
        LocalDate to = p.date("valid_to");
        List<Row> periods = LicensingDb.query(BILL_PERIODS_OF_METER, p.str("meter_key"));
        for (Row r : periods) {
            LocalDate last = lastDayOf(r.str("period_key"));
            if (last != null && !last.isBefore(from) && (to == null || last.isBefore(to))) {
                return true;
            }
        }
        return false;
    }

    /** The last GMT day of a {@code halo:YYYY-MM} period, or null for a key of another shape. */
    static LocalDate lastDayOf(String periodKey) {
        if (periodKey == null || !periodKey.matches("halo:\\d{4}-\\d{2}")) {
            return null;
        }
        return java.time.YearMonth.parse(periodKey.substring("halo:".length())).atEndOfMonth();
    }

    private boolean billTable() {
        if (billTableSeen) {
            return true;
        }
        Row r = LicensingDb.queryOne(BILL_TABLE);
        billTableSeen = r != null && r.lng("n", 0) > 0;
        return billTableSeen;
    }
}
