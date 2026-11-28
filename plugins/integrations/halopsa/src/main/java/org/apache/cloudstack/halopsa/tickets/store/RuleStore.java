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
package org.apache.cloudstack.halopsa.tickets.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.commons.lang3.StringUtils;

/** {@code halo_alert_rule}: load, save and the seed rules of DESIGN section 8.1 (inserted once, when the table is empty). */
public class RuleStore {

    public static Rule toRule(Row r) {
        return new Rule().setId(r.lng("id", 0)).setUuid(r.str("uuid")).setName(r.str("name")).setPriorityOrder(r.integer("priority_order", 100)).setSource(r.str("source"))
                .setMatchJson(r.str("match_json")).setClientResolution(Rule.Resolution.valueOf(r.str("client_resolution").toUpperCase())).setTicketTypeId(r.integer("halo_ticket_type_id", 27))
                .setSlaId(r.lng("halo_sla_id") == null ? null : r.lng("halo_sla_id").intValue()).setPriorityId(r.lng("halo_priority_id") == null ? null : r.lng("halo_priority_id").intValue())
                .setTeam(r.str("halo_team")).setCustomerVisible(r.bool("customer_visible")).setRecoveryJson(r.str("recovery_json")).setAutoResolve(r.bool("auto_resolve"))
                .setResolveStatusId(r.integer("resolve_status_id", 9)).setCorrelateWindowSeconds(r.integer("correlate_window_s", 86400))
                .setReoccurNoteIntervalSeconds(r.integer("reoccur_note_interval_s", 3600)).setEnabled(r.bool("enabled")).setNote(r.str("note"));
    }

    /** Enabled and disabled rules in evaluation order; a rule whose stored JSON no longer compiles is skipped with its error returned in {@code errors}. */
    public List<Rule> loadAll(List<String> errors) {
        List<Rule> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_alert_rule WHERE removed IS NULL ORDER BY priority_order, id")) {
            Rule rule = toRule(r);
            try {
                out.add(rule.compile());
            } catch (IllegalArgumentException e) {
                if (errors != null) {
                    errors.add(rule.getName() + ": " + e.getMessage());
                }
            }
        }
        return out;
    }

    public Rule find(String uuid) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_alert_rule WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : toRule(r);
    }

    public Rule insert(Rule r) {
        r.compile();
        String uuid = UUID.randomUUID().toString();
        long id = HaloDb.insert("INSERT INTO cloud.halo_alert_rule (uuid, name, priority_order, source, match_json, client_resolution, halo_ticket_type_id, halo_sla_id, halo_priority_id, halo_team, "
                + "customer_visible, recovery_json, auto_resolve, resolve_status_id, correlate_window_s, reoccur_note_interval_s, enabled, note, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                uuid, r.getName(), r.getPriorityOrder(), r.getSource(), r.getMatchJson(), r.getClientResolution().name().toLowerCase(), r.getTicketTypeId(), r.getSlaId(), r.getPriorityId(),
                StringUtils.trimToNull(r.getTeam()), r.isCustomerVisible(), r.getRecoveryJson(), r.isAutoResolve(), r.getResolveStatusId(), r.getCorrelateWindowSeconds(),
                r.getReoccurNoteIntervalSeconds(), r.isEnabled(), r.getNote(), Instant.now());
        return r.setId(id).setUuid(uuid);
    }

    public void update(Rule r) {
        r.compile();
        HaloDb.update("UPDATE cloud.halo_alert_rule SET name = ?, priority_order = ?, source = ?, match_json = ?, client_resolution = ?, halo_ticket_type_id = ?, halo_sla_id = ?, halo_priority_id = ?, "
                + "halo_team = ?, customer_visible = ?, recovery_json = ?, auto_resolve = ?, resolve_status_id = ?, correlate_window_s = ?, reoccur_note_interval_s = ?, enabled = ?, note = ? WHERE id = ?",
                r.getName(), r.getPriorityOrder(), r.getSource(), r.getMatchJson(), r.getClientResolution().name().toLowerCase(), r.getTicketTypeId(), r.getSlaId(), r.getPriorityId(),
                StringUtils.trimToNull(r.getTeam()), r.isCustomerVisible(), r.getRecoveryJson(), r.isAutoResolve(), r.getResolveStatusId(), r.getCorrelateWindowSeconds(),
                r.getReoccurNoteIntervalSeconds(), r.isEnabled(), r.getNote(), r.getId());
    }

    public void remove(Rule r) {
        HaloDb.update("UPDATE cloud.halo_alert_rule SET removed = ?, enabled = 0 WHERE id = ?", Instant.now(), r.getId());
    }

    public void seedIfEmpty() {
        Row n = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_alert_rule");
        if (n != null && n.lng("n", 0) == 0) {
            for (Rule r : SeedRules.rules()) {
                insert(r);
            }
        }
    }
}
