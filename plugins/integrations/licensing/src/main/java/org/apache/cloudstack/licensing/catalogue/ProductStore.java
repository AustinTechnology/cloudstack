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
package org.apache.cloudstack.licensing.catalogue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;

/** JDBC access to {@code cloud.spla_product}. */
public class ProductStore {
    static final String COLS = "id, uuid, product_key, version, name, family, spla_part_number, spla_description, unit, basis, assign_scope, edition, min_per_vm, "
            + "min_per_processor, min_per_host, pack_size, oses_per_set, vm_state_basis, day_weighting, report_basis, billing_basis, implies_key, reportable, "
            + "billable, meter_key, meter_divisor, valid_from, valid_to, state";

    static Product map(Row r) {
        Product p = new Product();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.key = r.str("product_key");
        p.version = r.integer("version", 1);
        p.name = r.str("name");
        p.family = r.str("family");
        p.splaPartNumber = r.str("spla_part_number");
        p.splaDescription = r.str("spla_description");
        p.unit = r.str("unit");
        p.basis = r.str("basis");
        p.assignScope = r.str("assign_scope");
        p.edition = r.str("edition");
        p.minPerVm = r.integer("min_per_vm");
        p.minPerProcessor = r.integer("min_per_processor");
        p.minPerHost = r.integer("min_per_host");
        p.packSize = r.integer("pack_size");
        p.osesPerSet = r.integer("oses_per_set");
        p.vmStateBasis = r.str("vm_state_basis");
        p.dayWeighting = r.str("day_weighting");
        p.reportBasis = r.str("report_basis");
        p.billingBasis = r.str("billing_basis");
        p.impliesKey = r.str("implies_key");
        p.reportable = r.bool("reportable");
        p.billable = r.bool("billable");
        p.meterKey = r.str("meter_key");
        p.meterDivisor = r.integer("meter_divisor", 1);
        p.validFrom = r.date("valid_from");
        p.validTo = r.date("valid_to");
        p.state = r.str("state");
        return p;
    }

    public List<Product> all() {
        List<Product> out = new ArrayList<>();
        for (Row r : LicensingDb.query("SELECT " + COLS + " FROM cloud.spla_product ORDER BY product_key, version")) {
            out.add(map(r));
        }
        return out;
    }

    public Product findByUuid(String uuid) {
        Row r = LicensingDb.queryOne("SELECT " + COLS + " FROM cloud.spla_product WHERE uuid = ?", uuid);
        return r == null ? null : map(r);
    }

    /** The highest version of a key, or null. */
    public Product latest(String key) {
        Row r = LicensingDb.queryOne("SELECT " + COLS + " FROM cloud.spla_product WHERE product_key = ? ORDER BY version DESC LIMIT 1", key);
        return r == null ? null : map(r);
    }

    /** Every version in force on the day (a key has at most one). */
    public List<Product> inForce(LocalDate day) {
        List<Product> out = new ArrayList<>();
        for (Row r : LicensingDb.query("SELECT " + COLS + " FROM cloud.spla_product WHERE valid_from <= ? AND (valid_to IS NULL OR valid_to > ?) ORDER BY product_key",
                day, day)) {
            out.add(map(r));
        }
        return out;
    }

    public Product insert(Product p, Long userId) {
        p.uuid = UUID.randomUUID().toString();
        p.id = LicensingDb.insert("INSERT INTO cloud.spla_product (uuid, product_key, version, name, family, spla_part_number, spla_description, unit, basis, assign_scope, "
                + "edition, min_per_vm, min_per_processor, min_per_host, pack_size, oses_per_set, vm_state_basis, day_weighting, report_basis, billing_basis, implies_key, "
                + "reportable, billable, meter_key, meter_divisor, valid_from, valid_to, state, created, created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                p.uuid, p.key, p.version, p.name, p.family, p.splaPartNumber, p.splaDescription, p.unit, p.basis, p.assignScope, p.edition, p.minPerVm,
                p.minPerProcessor, p.minPerHost, p.packSize, p.osesPerSet, p.vmStateBasis, p.dayWeighting, p.reportBasis, p.billingBasis, p.impliesKey, p.reportable,
                p.billable, p.meterKey, p.meterDivisor, p.validFrom, p.validTo, p.state, Instant.now(), userId);
        return p;
    }

    /** Ends a version: {@code valid_to} is the first day it no longer applies. */
    public void end(long id, LocalDate validTo, boolean retire) {
        LicensingDb.update("UPDATE cloud.spla_product SET valid_to = ?, state = ? WHERE id = ?", validTo, retire ? "retired" : "active", id);
    }

    /** Rewrites a version that has not started (nothing can have used it) or only its texts. */
    public void rewrite(Product p) {
        LicensingDb.update("UPDATE cloud.spla_product SET name = ?, family = ?, spla_part_number = ?, spla_description = ?, unit = ?, basis = ?, assign_scope = ?, edition = ?, "
                + "min_per_vm = ?, min_per_processor = ?, min_per_host = ?, pack_size = ?, oses_per_set = ?, vm_state_basis = ?, day_weighting = ?, report_basis = ?, "
                + "billing_basis = ?, implies_key = ?, reportable = ?, billable = ?, meter_key = ?, meter_divisor = ?, valid_from = ? WHERE id = ?",
                p.name, p.family, p.splaPartNumber, p.splaDescription, p.unit, p.basis, p.assignScope, p.edition, p.minPerVm, p.minPerProcessor, p.minPerHost, p.packSize,
                p.osesPerSet, p.vmStateBasis, p.dayWeighting, p.reportBasis, p.billingBasis, p.impliesKey, p.reportable, p.billable, p.meterKey, p.meterDivisor, p.validFrom,
                p.id);
    }
}
