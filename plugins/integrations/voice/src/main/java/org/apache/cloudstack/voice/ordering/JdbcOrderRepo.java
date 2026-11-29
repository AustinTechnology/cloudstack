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

/** {@link OrderRow.Repo} over {@link VoiceDb}. */
public class JdbcOrderRepo implements OrderRow.Repo {
    private static final String INSERT = "INSERT INTO cloud.voice_order (uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, setup_fee,"
            + " quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    private static final String FIND = "SELECT id, uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, " + "setup_fee, quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated FROM cloud.voice_order WHERE uuid = ?";
    private static final String FIND_JOB = "SELECT id, uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, " + "setup_fee, quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated FROM cloud.voice_order WHERE job_uuid = ?";
    private static final String CLAIM = "UPDATE cloud.voice_order SET state = 'submitted', job_uuid = ?, routing_json = ?, before_numbers = ?, updated = ? WHERE uuid = ? AND state = 'quoted'";
    private static final String SAVE = "UPDATE cloud.voice_order SET state = ?, numbers = ?, routing_json = ?, job_uuid = ?, error = ?, updated = ? WHERE uuid = ?";
    private static final String LIST_ALL = "SELECT id, uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, " + "setup_fee, quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated FROM cloud.voice_order ORDER BY created DESC, id DESC LIMIT 500";
    private static final String LIST_DOMAIN = "SELECT id, uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, " + "setup_fee, quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated FROM cloud.voice_order WHERE domain_id = ? ORDER BY created DESC, id DESC LIMIT 500";
    private static final String LIST_STATE = "SELECT id, uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, " + "setup_fee, quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated FROM cloud.voice_order WHERE state = ? ORDER BY created DESC, id DESC LIMIT 500";
    private static final String LIST_DOMAIN_STATE = "SELECT id, uuid, provider_id, kind, domain_id, suburb, ipnd_location_id, ipnd_location_name, range_size, price_month, " + "setup_fee, quote_expires, state, numbers, before_numbers, routing_json, job_uuid, error, user_id, created, updated FROM cloud.voice_order WHERE domain_id = ? AND state = ? ORDER BY created DESC, id DESC LIMIT 500";
    private static final String PENDING = "SELECT COALESCE(SUM(range_size), 0) AS n FROM cloud.voice_order WHERE domain_id = ? AND state IN ('submitted', 'sent', 'timedout') AND updated > ?";
    /** How long a freshly ordered number may be missing from the numbers sync, and so from the limit count. */
    static final long PENDING_SECONDS = 1800;

    private static OrderRow map(Row r) {
        OrderRow o = new OrderRow();
        o.id = r.lng("id", 0);
        o.uuid = r.str("uuid");
        o.providerId = r.lng("provider_id", 0);
        o.kind = r.str("kind");
        o.domainId = r.lng("domain_id", 0);
        o.suburb = r.str("suburb");
        o.ipndLocationId = r.str("ipnd_location_id");
        o.ipndLocationName = r.str("ipnd_location_name");
        o.rangeSize = r.integer("range_size", 1);
        o.priceMonth = r.str("price_month");
        o.setupFee = r.str("setup_fee");
        o.quoteExpires = r.instant("quote_expires");
        o.state = r.str("state");
        o.numbers = r.str("numbers");
        o.beforeNumbers = r.str("before_numbers");
        o.routingJson = r.str("routing_json");
        o.jobUuid = r.str("job_uuid");
        o.error = r.str("error");
        o.userId = r.lng("user_id");
        o.created = r.instant("created");
        o.updated = r.instant("updated");
        return o;
    }

    @Override
    public void insert(OrderRow r) {
        Instant now = Instant.now();
        r.created = now;
        r.updated = now;
        r.id = VoiceDb.insert(INSERT, r.uuid, r.providerId, r.kind, r.domainId, r.suburb, r.ipndLocationId, r.ipndLocationName, r.rangeSize, r.priceMonth, r.setupFee,
                r.quoteExpires, r.state, r.numbers, r.beforeNumbers, r.routingJson, r.jobUuid, r.error, r.userId, now, now);
    }

    @Override
    public OrderRow find(String uuid) {
        Row r = VoiceDb.queryOne(FIND, uuid);
        return r == null ? null : map(r);
    }

    @Override
    public OrderRow findByJob(String jobUuid) {
        Row r = VoiceDb.queryOne(FIND_JOB, jobUuid);
        return r == null ? null : map(r);
    }

    @Override
    public boolean claim(String uuid, String jobUuid, String routingJson, String beforeNumbers) {
        return VoiceDb.update(CLAIM, jobUuid, routingJson, beforeNumbers, Instant.now(), uuid) == 1;
    }

    @Override
    public void save(OrderRow r) {
        r.updated = Instant.now();
        VoiceDb.update(SAVE, r.state, r.numbers, r.routingJson, r.jobUuid, StringUtils.abbreviate(r.error, 1000), r.updated, r.uuid);
    }

    @Override
    public List<OrderRow> list(Long domainId, String state) {
        List<Row> rows;
        if (domainId == null && state == null) {
            rows = VoiceDb.query(LIST_ALL);
        } else if (state == null) {
            rows = VoiceDb.query(LIST_DOMAIN, domainId);
        } else if (domainId == null) {
            rows = VoiceDb.query(LIST_STATE, state);
        } else {
            rows = VoiceDb.query(LIST_DOMAIN_STATE, domainId, state);
        }
        List<OrderRow> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public long pendingNumbers(long domainId) {
        Row r = VoiceDb.queryOne(PENDING, domainId, Instant.now().minusSeconds(PENDING_SECONDS));
        return r == null ? 0 : r.lng("n", 0);
    }
}
