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
package org.apache.cloudstack.halopsa.provisioning.store;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderLineRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderState;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/** JDBC implementation over the plugin-owned {@code cloud.halo_order*}, {@code halo_deploy_job} and {@code halo_order_catalog} tables. */
public class JdbcOrderStore implements OrderStore {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int NOTE_MAX = 1000;
    private static final int ERROR_MAX = 2000;

    // ------------------------------------------------------------------ catalogue

    static CatalogItem mapCatalog(Row r) {
        CatalogItem c = new CatalogItem();
        c.id = r.lng("id", 0);
        c.uuid = r.str("uuid");
        c.haloItemId = r.lng("halo_item_id", 0);
        c.kind = r.str("kind");
        c.zoneUuid = r.str("zone_uuid");
        c.serviceOfferingUuid = r.str("service_offering_uuid");
        c.diskOfferingUuid = r.str("disk_offering_uuid");
        c.templateUuid = r.str("template_uuid");
        c.networkOfferingUuid = r.str("network_offering_uuid");
        c.vpcOfferingUuid = r.str("vpc_offering_uuid");
        c.enabled = r.bool("enabled");
        String d = r.str("defaults_json");
        if (d != null && !d.isEmpty()) {
            try {
                c.defaults = MAPPER.readValue(d, new TypeReference<LinkedHashMap<String, String>>() { });
            } catch (java.io.IOException e) {
                c.defaults = new LinkedHashMap<>();
            }
        }
        return c;
    }

    @Override
    public List<CatalogItem> catalog() {
        List<CatalogItem> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_order_catalog ORDER BY halo_item_id")) {
            out.add(mapCatalog(r));
        }
        return out;
    }

    @Override
    public CatalogItem catalogByUuid(String uuid) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_order_catalog WHERE uuid = ?", uuid);
        return r == null ? null : mapCatalog(r);
    }

    @Override
    public CatalogItem saveCatalog(CatalogItem c) {
        String defaults;
        try {
            defaults = c.defaults == null || c.defaults.isEmpty() ? null : MAPPER.writeValueAsString(c.defaults);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        if (c.id == 0) {
            c.uuid = UUID.randomUUID().toString();
            c.id = HaloDb.insert("INSERT INTO cloud.halo_order_catalog (uuid, halo_item_id, kind, zone_uuid, service_offering_uuid, disk_offering_uuid, template_uuid, network_offering_uuid, vpc_offering_uuid, defaults_json, enabled) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?)", c.uuid, c.haloItemId, c.kind, c.zoneUuid, c.serviceOfferingUuid, c.diskOfferingUuid, c.templateUuid, c.networkOfferingUuid, c.vpcOfferingUuid, defaults, c.enabled);
        } else {
            HaloDb.update("UPDATE cloud.halo_order_catalog SET kind = ?, zone_uuid = ?, service_offering_uuid = ?, disk_offering_uuid = ?, template_uuid = ?, network_offering_uuid = ?, vpc_offering_uuid = ?, defaults_json = ?, enabled = ? WHERE id = ?",
                    c.kind, c.zoneUuid, c.serviceOfferingUuid, c.diskOfferingUuid, c.templateUuid, c.networkOfferingUuid, c.vpcOfferingUuid, defaults, c.enabled, c.id);
        }
        return c;
    }

    @Override
    public boolean deleteCatalog(long id) {
        return HaloDb.update("DELETE FROM cloud.halo_order_catalog WHERE id = ?", id) > 0;
    }

    @Override
    public boolean catalogInUse(long id) {
        return HaloDb.queryOne("SELECT id FROM cloud.halo_order_line WHERE catalog_id = ? LIMIT 1", id) != null;
    }

    // ------------------------------------------------------------------ orders

    static OrderRow mapOrder(Row r) {
        OrderRow o = new OrderRow();
        o.id = r.lng("id", 0);
        o.uuid = r.str("uuid");
        o.soId = r.lng("halo_salesorder_id", 0);
        o.quoteId = r.lng("halo_quote_id");
        o.clientId = r.lng("halo_client_id", 0);
        o.changeSeq = r.lng("halo_change_seq");
        o.lastUpdate = r.instant("halo_last_update");
        o.mappingId = r.lng("mapping_id");
        o.state = OrderState.valueOf(r.str("state"));
        o.statusNote = r.str("status_note");
        o.planJson = r.str("plan_json");
        o.planRevision = r.integer("plan_revision", 0);
        o.needsInputJson = r.str("needs_input_json");
        o.overridesJson = r.str("overrides_json");
        o.approvedBy = r.lng("approved_by");
        o.approved = r.bool("approved");
        o.approvedAt = r.instant("approved_at");
        o.ticketLinkId = r.lng("ticket_link_id");
        o.haloTicketId = r.lng("halo_ticket_id");
        o.failureReason = r.str("failure_reason");
        o.created = r.instant("created");
        o.updated = r.instant("updated");
        return o;
    }

    private static List<OrderRow> orders(String sql, Object... args) {
        List<OrderRow> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql, args)) {
            out.add(mapOrder(r));
        }
        return out;
    }

    @Override
    public OrderRow findBySo(long soId) {
        List<OrderRow> l = orders("SELECT * FROM cloud.halo_order WHERE halo_salesorder_id = ?", soId);
        return l.isEmpty() ? null : l.get(0);
    }

    @Override
    public OrderRow findByUuid(String uuid) {
        List<OrderRow> l = orders("SELECT * FROM cloud.halo_order WHERE uuid = ?", uuid);
        return l.isEmpty() ? null : l.get(0);
    }

    @Override
    public OrderRow findById(long id) {
        List<OrderRow> l = orders("SELECT * FROM cloud.halo_order WHERE id = ?", id);
        return l.isEmpty() ? null : l.get(0);
    }

    @Override
    public List<OrderRow> all() {
        return orders("SELECT * FROM cloud.halo_order ORDER BY id DESC");
    }

    @Override
    public List<OrderRow> inStates(OrderState... states) {
        StringBuilder in = new StringBuilder();
        Object[] args = new Object[states.length];
        for (int i = 0; i < states.length; i++) {
            in.append(i == 0 ? "?" : ",?");
            args[i] = states[i].db();
        }
        return orders("SELECT * FROM cloud.halo_order WHERE state IN (" + in + ") ORDER BY id", args);
    }

    @Override
    public OrderRow create(OrderRow o) {
        Instant now = Instant.now();
        o.uuid = UUID.randomUUID().toString();
        o.created = now;
        o.updated = now;
        o.id = HaloDb.insert("INSERT INTO cloud.halo_order (uuid, halo_salesorder_id, halo_quote_id, halo_client_id, halo_change_seq, halo_last_update, state, status_note, plan_revision, created, updated) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                o.uuid, o.soId, o.quoteId, o.clientId, o.changeSeq, o.lastUpdate, o.state.db(), StringUtils.abbreviate(o.statusNote, NOTE_MAX), o.planRevision, now, now);
        return o;
    }

    @Override
    public boolean savePlan(OrderRow o, OrderState expected) {
        int n = HaloDb.update("UPDATE cloud.halo_order SET halo_quote_id = ?, halo_client_id = ?, halo_change_seq = ?, halo_last_update = ?, mapping_id = ?, status_note = ?, plan_json = ?, plan_revision = ?, needs_input_json = ?, updated = ? "
                + "WHERE id = ? AND state = ?", o.quoteId, o.clientId, o.changeSeq, o.lastUpdate, o.mappingId, StringUtils.abbreviate(o.statusNote, NOTE_MAX), o.planJson, o.planRevision, o.needsInputJson, Instant.now(), o.id, expected.db());
        return n > 0;
    }

    @Override
    public boolean transition(long orderId, OrderState from, OrderState to, String note, String failureReason) {
        if (!from.canMoveTo(to)) {
            throw new IllegalStateException("Illegal order move " + from + " to " + to);
        }
        int n = HaloDb.update("UPDATE cloud.halo_order SET state = ?, status_note = COALESCE(?, status_note), failure_reason = ?, updated = ? WHERE id = ? AND state = ?",
                to.db(), StringUtils.abbreviate(note, NOTE_MAX), to == OrderState.FAILED ? StringUtils.abbreviate(failureReason, ERROR_MAX) : null, Instant.now(), orderId, from.db());
        return n > 0;
    }

    @Override
    public void saveApproval(long orderId, Long userId, boolean approved) {
        HaloDb.update("UPDATE cloud.halo_order SET approved = ?, approved_by = ?, approved_at = ?, updated = ? WHERE id = ?", approved, userId, approved ? Instant.now() : null, Instant.now(), orderId);
    }

    @Override
    public void saveTicket(long orderId, Long linkId, Long haloTicketId) {
        HaloDb.update("UPDATE cloud.halo_order SET ticket_link_id = ?, halo_ticket_id = ?, updated = ? WHERE id = ?", linkId, haloTicketId, Instant.now(), orderId);
    }

    @Override
    public void saveChangeSeq(long orderId, Long changeSeq, Instant lastUpdate) {
        HaloDb.update("UPDATE cloud.halo_order SET halo_change_seq = ?, halo_last_update = ?, updated = ? WHERE id = ?", changeSeq, lastUpdate, Instant.now(), orderId);
    }

    @Override
    public void saveOverrides(long orderId, String overridesJson) {
        HaloDb.update("UPDATE cloud.halo_order SET overrides_json = ?, updated = ? WHERE id = ?", overridesJson, Instant.now(), orderId);
    }

    @Override
    public Map<String, Long> countByState() {
        Map<String, Long> m = new LinkedHashMap<>();
        for (Row r : HaloDb.query("SELECT state, COUNT(*) AS n FROM cloud.halo_order GROUP BY state ORDER BY state")) {
            m.put(r.str("state"), r.lng("n", 0));
        }
        return m;
    }

    // ------------------------------------------------------------------ lines and jobs

    @Override
    public List<OrderLineRow> lines(long orderId) {
        List<OrderLineRow> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_order_line WHERE order_id = ? ORDER BY halo_line_id", orderId)) {
            OrderLineRow l = new OrderLineRow();
            l.id = r.lng("id", 0);
            l.orderId = r.lng("order_id", 0);
            l.haloLineId = r.lng("halo_line_id", 0);
            l.haloItemId = r.lng("halo_item_id");
            l.itemName = r.str("item_name");
            Object q = r.get("quantity");
            l.quantity = q instanceof BigDecimal ? (BigDecimal) q : q == null ? BigDecimal.ZERO : new BigDecimal(q.toString());
            l.description = r.str("description");
            l.catalogId = r.lng("catalog_id");
            l.paramsJson = r.str("params_json");
            l.state = r.str("state");
            out.add(l);
        }
        return out;
    }

    @Override
    public void replaceLines(long orderId, List<OrderLineRow> lines) {
        HaloDb.update("DELETE FROM cloud.halo_order_line WHERE order_id = ?", orderId);
        for (OrderLineRow l : lines) {
            HaloDb.update("INSERT INTO cloud.halo_order_line (order_id, halo_line_id, halo_item_id, item_name, quantity, description, catalog_id, params_json, state) VALUES (?,?,?,?,?,?,?,?,?)",
                    orderId, l.haloLineId, l.haloItemId, StringUtils.abbreviate(l.itemName, 255), l.quantity, l.description, l.catalogId, l.paramsJson, l.state);
        }
    }

    static DeployJob mapJob(Row r) {
        DeployJob j = new DeployJob();
        j.id = r.lng("id", 0);
        j.uuid = r.str("uuid");
        j.orderId = r.lng("order_id", 0);
        j.orderLineId = r.lng("order_line_id");
        j.seq = r.integer("seq", 0);
        j.step = r.str("step");
        j.naturalKey = r.str("natural_key");
        j.paramsJson = r.str("params_json");
        j.state = r.str("state");
        j.asyncJobId = r.lng("async_job_id");
        j.resultType = r.str("result_type");
        j.resultUuid = r.str("result_uuid");
        j.attempts = r.integer("attempts", 0);
        j.error = r.str("error");
        j.started = r.instant("started");
        j.finished = r.instant("finished");
        return j;
    }

    @Override
    public List<DeployJob> jobs(long orderId) {
        List<DeployJob> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_deploy_job WHERE order_id = ? ORDER BY seq, id", orderId)) {
            out.add(mapJob(r));
        }
        return out;
    }

    @Override
    public DeployJob jobByUuid(String uuid) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_deploy_job WHERE uuid = ?", uuid);
        return r == null ? null : mapJob(r);
    }

    @Override
    public void insertJobs(long orderId, List<DeployJob> jobs) {
        for (DeployJob j : jobs) {
            HaloDb.update("INSERT IGNORE INTO cloud.halo_deploy_job (uuid, order_id, order_line_id, seq, step, natural_key, params_json, state, attempts) VALUES (?,?,?,?,?,?,?,?,0)",
                    UUID.randomUUID().toString(), orderId, j.orderLineId, j.seq, j.step, j.naturalKey, j.paramsJson, DeployJob.PENDING);
        }
    }

    @Override
    public void saveJob(DeployJob j) {
        HaloDb.update("UPDATE cloud.halo_deploy_job SET params_json = ?, state = ?, async_job_id = ?, result_type = ?, result_uuid = ?, attempts = ?, error = ?, started = ?, finished = ? WHERE id = ?",
                j.paramsJson, j.state, j.asyncJobId, j.resultType, j.resultUuid, j.attempts, StringUtils.abbreviate(j.error, ERROR_MAX), j.started, j.finished, j.id);
    }
}
