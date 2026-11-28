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
import org.apache.cloudstack.halopsa.tickets.engine.Ports.LinkStore;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Outcome;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.commons.lang3.StringUtils;

/** {@code halo_ticket_link} and {@code halo_signal} in the database. */
public class LinkStoreJdbc implements LinkStore {

    public static Link toLink(Row r) {
        return new Link().setId(r.lng("id", 0)).setUuid(r.str("uuid")).setDedupeKey(r.str("dedupe_key")).setHaloTicketId(r.lng("halo_ticket_id"))
                .setHaloClientId(r.lng("halo_client_id", 0)).setRuleId(r.lng("rule_id")).setOrigin(r.str("origin")).setResourceType(r.str("resource_type"))
                .setResourceUuid(r.str("resource_uuid")).setCustomerVisible(r.bool("customer_visible")).setSummary(r.str("summary")).setState(r.str("state"))
                .setOccurrenceCount(r.integer("occurrence_count", 1)).setFirstSeen(r.instant("first_seen")).setLastSeen(r.instant("last_seen"))
                .setLastNote(r.instant("last_note")).setResolved(r.instant("resolved")).setCreateAttempts(r.integer("create_attempts", 0));
    }

    @Override
    public Link findOpen(String key) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_ticket_link WHERE dedupe_key = ? AND state = 'open' ORDER BY id DESC LIMIT 1", key);
        return r == null ? null : toLink(r);
    }

    public Link byId(long id) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_ticket_link WHERE id = ?", id);
        return r == null ? null : toLink(r);
    }

    @Override
    public Link insert(Link l) {
        String uuid = UUID.randomUUID().toString();
        long id = HaloDb.insert("INSERT INTO cloud.halo_ticket_link (uuid, dedupe_key, halo_ticket_id, halo_client_id, rule_id, origin, resource_type, resource_uuid, customer_visible, "
                + "summary, state, occurrence_count, first_seen, last_seen, last_note, resolved, create_attempts, created_by_user_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,NULL)",
                uuid, l.getDedupeKey(), l.getHaloTicketId(), l.getHaloClientId(), l.getRuleId(), l.getOrigin(), l.getResourceType(), l.getResourceUuid(), l.isCustomerVisible(),
                StringUtils.abbreviate(l.getSummary(), 255), l.getState(), l.getOccurrenceCount(), l.getFirstSeen(), l.getLastSeen(), l.getLastNote(), l.getResolved(), l.getCreateAttempts());
        return l.setId(id).setUuid(uuid);
    }

    @Override
    public void update(Link l) {
        HaloDb.update("UPDATE cloud.halo_ticket_link SET halo_ticket_id = ?, state = ?, occurrence_count = ?, last_seen = ?, last_note = ?, resolved = ?, create_attempts = ?, customer_visible = ? WHERE id = ?",
                l.getHaloTicketId(), l.getState(), l.getOccurrenceCount(), l.getLastSeen(), l.getLastNote(), l.getResolved(), l.getCreateAttempts(), l.isCustomerVisible(), l.getId());
    }

    @Override
    public List<Link> openLinks() {
        List<Link> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_ticket_link WHERE state = 'open' ORDER BY id")) {
            out.add(toLink(r));
        }
        return out;
    }

    @Override
    public int countCreatedSince(long clientId, Instant since) {
        Row r = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_ticket_link WHERE halo_client_id = ? AND origin IN ('alert','plugin') AND first_seen >= ?", clientId, since);
        return r == null ? 0 : (int) r.lng("n", 0);
    }

    @Override
    public void recordSignal(Signal s, String key, Rule rule, Outcome outcome, String detail, Instant now) {
        HaloDb.insert("INSERT INTO cloud.halo_signal (source, source_id, name, subject, dedupe_key, rule_id, outcome, detail, created) VALUES (?,?,?,?,?,?,?,?,?)",
                s.getSource(), s.getSourceId(), StringUtils.abbreviate(s.getName(), 128), StringUtils.abbreviate(s.getSubject(), 255), key, rule == null ? null : rule.getId(),
                outcome.name(), StringUtils.abbreviate(detail, 512), now);
    }
}
