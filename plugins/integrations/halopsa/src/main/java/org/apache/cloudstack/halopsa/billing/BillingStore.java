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
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.cloudstack.halopsa.billing.engine.Claim;
import org.apache.cloudstack.halopsa.billing.engine.DetailRow;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine;
import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** SQL for the billing tables. Rows to and from the engine classes; no business rules here. */
public final class BillingStore {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private BillingStore() {
    }

    // ------------------------------------------------------------------ SKU map

    public static Sku toSku(Row r) {
        Sku s = new Sku().setId(r.lng("id", 0)).setUuid(r.str("uuid")).setName(r.str("name")).setHaloItemId(r.lng("halo_item_id", 0))
                .setModel(Sku.Model.valueOf(r.str("model").toUpperCase())).setSource(Sku.Source.valueOf(r.str("source")))
                .setBasis(Sku.Basis.valueOf(r.str("basis").toUpperCase())).setRounding(Sku.Rounding.valueOf(r.str("rounding").toUpperCase()))
                .setEnabled(r.bool("enabled")).setValidFrom(r.instant("valid_from")).setValidTo(r.instant("valid_to"));
        Object min = r.get("min_per_vm");
        if (min != null) {
            s.setMinPerVm((BigDecimal) min);
        }
        applyFilter(s, r.str("filter_json"));
        return s;
    }

    static void applyFilter(Sku s, String json) {
        if (json == null || json.trim().isEmpty()) {
            return;
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            for (JsonNode o : n.path("offeringUuids")) {
                s.getOfferingUuids().add(o.asText());
            }
            for (JsonNode h : n.path("hypervisors")) {
                s.getHypervisors().add(h.asText());
            }
            s.setExcludeSourceNat(n.path("excludeSourceNat").asBoolean(false));
            if (n.hasNonNull("meter")) {
                s.setMeterKey(n.path("meter").asText());
            }
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("filter is not valid JSON: " + e.getMessage());
        }
    }

    /** Checks a filter and returns it normalised (unknown keys are refused: a typo would silently widen the SKU). */
    public static String normaliseFilter(String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            ObjectNode out = MAPPER.createObjectNode();
            java.util.Iterator<String> names = n.fieldNames();
            while (names.hasNext()) {
                String k = names.next();
                switch (k) {
                    case "offeringUuids":
                    case "hypervisors":
                        if (!n.get(k).isArray()) {
                            throw new IllegalArgumentException(k + " must be a JSON array");
                        }
                        out.set(k, n.get(k));
                        break;
                    case "excludeSourceNat":
                        out.put(k, n.get(k).asBoolean());
                        break;
                    case "meter":
                        if (!n.get(k).isTextual() || n.get(k).asText().trim().isEmpty()) {
                            throw new IllegalArgumentException("meter must be a non-empty string such as voice.calls");
                        }
                        out.put(k, n.get(k).asText().trim());
                        break;
                    default:
                        throw new IllegalArgumentException("unknown filter key '" + k + "': use offeringUuids, hypervisors, excludeSourceNat or meter");
                }
            }
            return out.size() == 0 ? null : out.toString();
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("filter is not valid JSON: " + e.getMessage());
        }
    }

    public static List<Sku> skus(boolean enabledOnly) {
        List<Sku> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_sku_map WHERE removed IS NULL" + (enabledOnly ? " AND enabled = 1" : "") + " ORDER BY id")) {
            out.add(toSku(r));
        }
        return out;
    }

    // ------------------------------------------------------------------ claims

    public static List<Claim> openClaims() {
        List<Claim> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_billing_line_claim WHERE released IS NULL ORDER BY id")) {
            out.add(new Claim(r.lng("id", 0), r.lng("halo_client_id", 0), r.lng("halo_recurring_invoice_id", 0), r.lng("halo_line_id", 0), r.lng("halo_item_id", 0), r.lng("sku_map_id", 0)));
        }
        return out;
    }

    /** Quantity of the latest applied line of each claim. */
    public static Map<Long, BigDecimal> lastWrittenByClaim() {
        Map<Long, BigDecimal> out = new HashMap<>();
        for (Row r : HaloDb.query("SELECT l.claim_id, l.proposed_qty FROM cloud.halo_billing_line l JOIN (SELECT claim_id, MAX(id) AS mid FROM cloud.halo_billing_line "
                + "WHERE state = 'applied' AND claim_id IS NOT NULL AND line_kind IN ('quantity','metered','priced') GROUP BY claim_id) m ON l.id = m.mid")) {
            out.put(r.lng("claim_id"), (BigDecimal) r.get("proposed_qty"));
        }
        return out;
    }

    /** Unit price of the latest applied PRICED line of each claim. */
    public static Map<Long, BigDecimal> lastWrittenPriceByClaim() {
        Map<Long, BigDecimal> out = new HashMap<>();
        for (Row r : HaloDb.query("SELECT l.claim_id, l.proposed_price FROM cloud.halo_billing_line l JOIN (SELECT claim_id, MAX(id) AS mid FROM cloud.halo_billing_line "
                + "WHERE state = 'applied' AND claim_id IS NOT NULL AND line_kind = 'priced' GROUP BY claim_id) m ON l.id = m.mid")) {
            out.put(r.lng("claim_id"), (BigDecimal) r.get("proposed_price"));
        }
        return out;
    }

    /** Columns added after the first release; the CREATE TABLE has them too, so a fresh install finds them present. */
    public static void ensureColumns() {
        SchemaInstaller.addColumnIfMissing("halo_billing_line", "proposed_price", "decimal(18,4) DEFAULT NULL");
        SchemaInstaller.addColumnIfMissing("halo_billing_line", "last_written_price", "decimal(18,4) DEFAULT NULL");
        SchemaInstaller.addColumnIfMissing("halo_billing_line", "proposed_description", "varchar(1000) DEFAULT NULL");
        SchemaInstaller.addColumnIfMissing("halo_billing_line", "source_key", "varchar(40) DEFAULT NULL");
        SchemaInstaller.addColumnIfMissing("halo_billing_line", "snapshot_key", "varchar(100) DEFAULT NULL");
        SchemaInstaller.addColumnIfMissing("halo_billing_line", "domain_ids", "varchar(1000) DEFAULT NULL");
    }

    // ------------------------------------------------------------------ runs

    public static long insertRun(String kind, String period, Instant start, Instant end, String mode, Instant usageComplete, Long supersedes, Long userId) {
        return HaloDb.insert("INSERT INTO cloud.halo_billing_run (uuid, kind, `period`, period_start, period_end, mode, usage_complete_through, state, supersedes_run_id, created_by, created) "
                + "VALUES (?,?,?,?,?,?,?,'collecting',?,?,?)", UUID.randomUUID().toString(), kind, period, start, end, mode, usageComplete, supersedes, userId, Instant.now());
    }

    public static Row run(long id) {
        return HaloDb.queryOne("SELECT * FROM cloud.halo_billing_run WHERE id = ?", id);
    }

    public static Row runByUuid(String uuid) {
        return HaloDb.queryOne("SELECT * FROM cloud.halo_billing_run WHERE uuid = ?", uuid);
    }

    public static void setRunState(long id, String state, String error) {
        HaloDb.update("UPDATE cloud.halo_billing_run SET state = ?, error = ? WHERE id = ?", state, error == null ? null : abbreviate(error, 2000), id);
    }

    static String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    public static void setTotals(long runId, String json) {
        HaloDb.update("UPDATE cloud.halo_billing_run SET totals_json = ? WHERE id = ?", json, runId);
    }

    public static void insertDetails(long runId, List<DetailRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        HaloDb.run(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO cloud.halo_billing_detail (run_id, usage_day, mapping_id, halo_client_id, resource_type, resource_uuid, resource_name, "
                    + "domain_uuid, sku_map_id, quantity, excluded_reason) VALUES (?,?,?,?,?,?,?,?,?,?,?)")) {
                for (DetailRow d : rows) {
                    ps.setLong(1, runId);
                    ps.setDate(2, java.sql.Date.valueOf(d.getDay()));
                    ps.setObject(3, d.getMappingId());
                    ps.setObject(4, d.getHaloClientId());
                    ps.setString(5, d.getResourceType());
                    ps.setString(6, d.getResourceUuid());
                    ps.setString(7, d.getResourceName() == null ? null : abbreviate(d.getResourceName(), 255));
                    ps.setString(8, d.getDomainUuid());
                    ps.setLong(9, d.getSkuMapId());
                    ps.setBigDecimal(10, d.getQuantity().setScale(6, java.math.RoundingMode.HALF_UP));
                    ps.setString(11, d.getExcludedReason());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }

    public static void insertLines(long runId, List<PlannedLine> lines) {
        for (PlannedLine l : lines) {
            HaloDb.insert("INSERT INTO cloud.halo_billing_line (uuid, run_id, halo_client_id, halo_client_name, claim_id, halo_recurring_invoice_id, halo_line_id, halo_item_id, sku_map_id, "
                    + "line_kind, raw_qty, halo_qty_at_preview, last_written_qty, proposed_qty, unit_price_seen, item_decimals, ri_next_creation, state, correction_of_line_id, note, "
                    + "proposed_price, last_written_price, proposed_description, source_key, snapshot_key, domain_ids) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", UUID.randomUUID().toString(), runId, l.getHaloClientId(), l.getHaloClientName(), l.getClaimId(),
                    l.getRecurringInvoiceId(), l.getLineId(), l.getItemId(), l.getSkuMapId(), l.getKind().name().toLowerCase(), l.getRawQty(), l.getHaloQty(), l.getLastWrittenQty(),
                    l.getProposedQty(), l.getUnitPrice(), l.getItemDecimals(), l.getRiNextCreation(), l.getState().db(), l.getCorrectionOfLineId(),
                    l.getNote() == null || l.getNote().isEmpty() ? null : abbreviate(l.getNote(), 1000), l.getProposedPrice(), l.getLastWrittenPrice(),
                    l.getDescription() == null ? null : abbreviate(l.getDescription(), 1000), l.getSourceKey(), l.getSnapshotKey(),
                    l.getDomainIds().isEmpty() ? null : l.getDomainIds().stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")));
        }
    }

    public static Set<Long> clientsOfLines(long runId) {
        Set<Long> out = new HashSet<>();
        for (Row r : HaloDb.query("SELECT DISTINCT halo_client_id FROM cloud.halo_billing_line WHERE run_id = ?", runId)) {
            out.add(r.lng("halo_client_id"));
        }
        return out;
    }

    // ------------------------------------------------------------------ halo objects used in payloads

    public static String linePayload(long invoiceId, long lineId, BigDecimal qty, String descriptionField, String description) {
        return linePayload(invoiceId, lineId, qty, null, descriptionField, description);
    }

    /** The set-by-id write of one line; {@code unitPrice} is sent only for PRICED lines ({@code null} = leave Halo's price alone). */
    public static String linePayload(long invoiceId, long lineId, BigDecimal qty, BigDecimal unitPrice, String descriptionField, String description) {
        ArrayNode arr = MAPPER.createArrayNode();
        ObjectNode ri = arr.addObject();
        ri.put("id", invoiceId);
        ObjectNode line = ri.putArray("lines").addObject();
        line.put("id", lineId);
        line.put("qty_order", qty);
        if (unitPrice != null) {
            line.put("unit_price", unitPrice);
        }
        if (descriptionField != null && !descriptionField.isEmpty() && description != null) {
            line.put(descriptionField, description);
        }
        return arr.toString();
    }
}
