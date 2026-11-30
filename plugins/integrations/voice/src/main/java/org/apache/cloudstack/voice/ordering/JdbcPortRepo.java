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
package org.apache.cloudstack.voice.ordering;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.commons.lang3.StringUtils;

/** {@link PortRow.Repo} over {@link VoiceDb}. */
public class JdbcPortRepo implements PortRow.Repo {
    private static final String FIND = "SELECT id, uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, " + "status_changed, carrier_updated, followup_date, portdate, domain_id, completion_routing_json, completion_applied, timeline_json, timeline_read, first_seen, last_seen FROM cloud.voice_port WHERE provider_id = ? AND carrier_port_id = ?";
    private static final String FIND_UUID = "SELECT id, uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, " + "status_changed, carrier_updated, followup_date, portdate, domain_id, completion_routing_json, completion_applied, timeline_json, timeline_read, first_seen, last_seen FROM cloud.voice_port WHERE uuid = ?";
    private static final String INSERT = "INSERT INTO cloud.voice_port (uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, status_changed,"
            + " carrier_updated, followup_date, portdate, first_seen, last_seen) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    private static final String SAVE_SEEN = "UPDATE cloud.voice_port SET list_state = ?, description = ?, port_type = ?, losing_carrier = ?, numbers = ?, status = ?, status_changed = ?,"
            + " carrier_updated = ?, followup_date = ?, portdate = ?, last_seen = ? WHERE id = ?";
    private static final String SAVE_TIMELINE = "UPDATE cloud.voice_port SET timeline_json = ?, timeline_read = ?, numbers = ? WHERE id = ?";
    private static final String SAVE_LINK = "UPDATE cloud.voice_port SET domain_id = ?, completion_routing_json = ? WHERE id = ?";
    private static final String MARK_APPLIED = "UPDATE cloud.voice_port SET completion_applied = ? WHERE id = ?";
    private static final String LIST_ALL = "SELECT id, uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, " + "status_changed, carrier_updated, followup_date, portdate, domain_id, completion_routing_json, completion_applied, timeline_json, timeline_read, first_seen, last_seen FROM cloud.voice_port ORDER BY last_seen DESC, id DESC LIMIT 1000";
    private static final String LIST_DOMAIN = "SELECT id, uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, " + "status_changed, carrier_updated, followup_date, portdate, domain_id, completion_routing_json, completion_applied, timeline_json, timeline_read, first_seen, last_seen FROM cloud.voice_port WHERE domain_id = ? ORDER BY last_seen DESC, id DESC LIMIT 1000";
    private static final String PENDING = "SELECT id, uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, " + "status_changed, carrier_updated, followup_date, portdate, domain_id, completion_routing_json, completion_applied, timeline_json, timeline_read, first_seen, last_seen FROM cloud.voice_port WHERE provider_id = ? AND domain_id IS NOT NULL AND completion_applied IS NULL AND status = 'Completed'";
    private static final String NO_NUMBERS = "SELECT id, uuid, provider_id, carrier_port_id, list_state, description, port_type, losing_carrier, numbers, status, " + "status_changed, carrier_updated, followup_date, portdate, domain_id, completion_routing_json, completion_applied, timeline_json, timeline_read, first_seen, last_seen FROM cloud.voice_port WHERE provider_id = ? AND numbers IS NULL ORDER BY id DESC LIMIT ?";

    private static PortRow map(Row r) {
        PortRow p = new PortRow();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.providerId = r.lng("provider_id", 0);
        p.carrierPortId = r.str("carrier_port_id");
        p.listState = r.str("list_state");
        p.description = r.str("description");
        p.portType = r.str("port_type");
        p.losingCarrier = r.str("losing_carrier");
        p.numbers = r.str("numbers");
        p.status = r.str("status");
        p.statusChanged = r.instant("status_changed");
        p.carrierUpdated = r.str("carrier_updated");
        p.followupDate = r.str("followup_date");
        p.portDate = r.str("portdate");
        p.domainId = r.lng("domain_id");
        p.completionRoutingJson = r.str("completion_routing_json");
        p.completionApplied = r.instant("completion_applied");
        p.timelineJson = r.str("timeline_json");
        p.timelineRead = r.instant("timeline_read");
        p.firstSeen = r.instant("first_seen");
        p.lastSeen = r.instant("last_seen");
        return p;
    }

    private static List<PortRow> maps(List<Row> rows) {
        List<PortRow> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public PortRow find(long providerId, String carrierPortId) {
        Row r = VoiceDb.queryOne(FIND, providerId, carrierPortId);
        return r == null ? null : map(r);
    }

    @Override
    public PortRow findByUuid(String uuid) {
        Row r = VoiceDb.queryOne(FIND_UUID, uuid);
        return r == null ? null : map(r);
    }

    @Override
    public void insert(PortRow p) {
        Instant now = Instant.now();
        p.firstSeen = now;
        p.lastSeen = now;
        p.id = VoiceDb.insert(INSERT, p.uuid, p.providerId, p.carrierPortId, p.listState, StringUtils.abbreviate(p.description, 250), p.portType, StringUtils.abbreviate(p.losingCarrier, 60),
                p.numbers, StringUtils.abbreviate(p.status, 60), p.statusChanged, p.carrierUpdated, p.followupDate, p.portDate, now, now);
    }

    @Override
    public void saveSeen(PortRow p) {
        p.lastSeen = Instant.now();
        VoiceDb.update(SAVE_SEEN, p.listState, StringUtils.abbreviate(p.description, 250), p.portType, StringUtils.abbreviate(p.losingCarrier, 60), p.numbers,
                StringUtils.abbreviate(p.status, 60), p.statusChanged, p.carrierUpdated, p.followupDate, p.portDate, p.lastSeen, p.id);
    }

    @Override
    public void saveTimeline(PortRow p) {
        VoiceDb.update(SAVE_TIMELINE, p.timelineJson, p.timelineRead, p.numbers, p.id);
    }

    @Override
    public void saveLink(PortRow p) {
        VoiceDb.update(SAVE_LINK, p.domainId, p.completionRoutingJson, p.id);
    }

    @Override
    public void markApplied(PortRow p) {
        VoiceDb.update(MARK_APPLIED, p.completionApplied, p.id);
    }

    @Override
    public List<PortRow> list(Long domainId) {
        return maps(domainId == null ? VoiceDb.query(LIST_ALL) : VoiceDb.query(LIST_DOMAIN, domainId));
    }

    @Override
    public List<PortRow> pendingCompletion(long providerId) {
        return maps(VoiceDb.query(PENDING, providerId));
    }

    @Override
    public List<PortRow> withoutNumbers(long providerId, int limit) {
        return maps(VoiceDb.query(NO_NUMBERS, providerId, limit));
    }
}
