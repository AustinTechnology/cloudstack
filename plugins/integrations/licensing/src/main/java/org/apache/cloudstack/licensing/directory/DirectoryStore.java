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
package org.apache.cloudstack.licensing.directory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;

/** JDBC access to {@code cloud.spla_directory_source} and {@code cloud.spla_user_count}. */
public class DirectoryStore {
    // Each statement is one literal chain (no shared fragment constant) so tools/sql_audit.py and directory_smoke.py can read it.
    static final String SELECT_ACTIVE = "SELECT id, uuid, domain_id, kind, tenant_id, group_id, group_name, product_keys, enabled, created, created_by, removed"
            + " FROM cloud.spla_directory_source WHERE removed IS NULL ORDER BY domain_id, id";
    static final String SELECT_ALL = "SELECT id, uuid, domain_id, kind, tenant_id, group_id, group_name, product_keys, enabled, created, created_by, removed"
            + " FROM cloud.spla_directory_source ORDER BY domain_id, id";
    static final String SELECT_BY_UUID = "SELECT id, uuid, domain_id, kind, tenant_id, group_id, group_name, product_keys, enabled, created, created_by, removed"
            + " FROM cloud.spla_directory_source WHERE uuid = ?";
    static final String SELECT_BY_DOMAIN = "SELECT id, uuid, domain_id, kind, tenant_id, group_id, group_name, product_keys, enabled, created, created_by, removed"
            + " FROM cloud.spla_directory_source WHERE domain_id = ? AND removed IS NULL ORDER BY id";
    static final String INSERT_SOURCE = "INSERT INTO cloud.spla_directory_source (uuid, domain_id, kind, tenant_id, group_id, group_name, product_keys, enabled, created, created_by) "
            + "VALUES (?,?,?,?,?,?,?,?,?,?)";
    static final String UPDATE_SOURCE = "UPDATE cloud.spla_directory_source SET tenant_id = ?, group_id = ?, group_name = ?, product_keys = ?, enabled = ? WHERE id = ? AND removed IS NULL";
    static final String REMOVE_SOURCE = "UPDATE cloud.spla_directory_source SET removed = ?, enabled = 0 WHERE id = ? AND removed IS NULL";

    /** A good read replaces whatever the day holds. */
    static final String UPSERT_OK = "INSERT INTO cloud.spla_user_count (source_id, day, read_at, status, `count`, error_class) VALUES (?,?,?,'ok',?,NULL) "
            + "ON DUPLICATE KEY UPDATE read_at = VALUES(read_at), status = 'ok', `count` = VALUES(`count`), error_class = NULL";
    /** A failed read never replaces a good read of the same day. */
    static final String UPSERT_FAILED = "INSERT INTO cloud.spla_user_count (source_id, day, read_at, status, `count`, error_class) VALUES (?,?,?,'failed',NULL,?) "
            + "ON DUPLICATE KEY UPDATE read_at = IF(status = 'ok', read_at, VALUES(read_at)), error_class = IF(status = 'ok', error_class, VALUES(error_class))";
    static final String SELECT_DAY = "SELECT source_id, day, read_at, status, `count`, error_class"
            + " FROM cloud.spla_user_count WHERE source_id = ? AND day = ?";
    static final String SELECT_LATEST = "SELECT source_id, day, read_at, status, `count`, error_class"
            + " FROM cloud.spla_user_count WHERE source_id = ? ORDER BY day DESC LIMIT 1";
    static final String SELECT_LATEST_OK = "SELECT source_id, day, read_at, status, `count`, error_class"
            + " FROM cloud.spla_user_count WHERE source_id = ? AND status = 'ok' ORDER BY day DESC LIMIT 1";
    static final String SELECT_RECENT = "SELECT source_id, day, read_at, status, `count`, error_class"
            + " FROM cloud.spla_user_count WHERE source_id = ? ORDER BY day DESC LIMIT ?";
    static final String SELECT_RANGE = "SELECT source_id, day, read_at, status, `count`, error_class"
            + " FROM cloud.spla_user_count WHERE source_id = ? AND day >= ? AND day <= ? ORDER BY day DESC LIMIT 1000";
    /** The latest good count on or before the day, from a source that applied on it: the evaluator's input (DESIGN 3.2 user_count, 6.4). */
    static final String SELECT_FOR_DAY = "SELECT c.source_id, c.day, c.`count` FROM cloud.spla_user_count c JOIN cloud.spla_directory_source s ON s.id = c.source_id "
            + "WHERE s.domain_id = ? AND FIND_IN_SET(?, s.product_keys) > 0 AND (s.removed IS NULL OR DATE(s.removed) > ?) AND c.status = 'ok' AND c.day <= ? "
            + "ORDER BY c.day DESC, c.read_at DESC LIMIT 1";
    static final String SELECT_DOMAINS = "SELECT DISTINCT domain_id FROM cloud.spla_directory_source WHERE removed IS NULL AND FIND_IN_SET(?, product_keys) > 0";

    static DirectorySource mapSource(Row r) {
        DirectorySource s = new DirectorySource();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.domainId = r.lng("domain_id", 0);
        s.kind = r.str("kind");
        s.tenantId = r.str("tenant_id");
        s.groupId = r.str("group_id");
        s.groupName = r.str("group_name");
        s.productKeys = r.str("product_keys");
        s.enabled = r.bool("enabled");
        s.created = r.instant("created");
        s.createdBy = r.lng("created_by");
        s.removed = r.instant("removed");
        return s;
    }

    static Reading mapReading(Row r) {
        Reading x = new Reading();
        x.sourceId = r.lng("source_id", 0);
        x.day = r.date("day");
        x.readAt = r.instant("read_at");
        x.status = r.str("status");
        x.count = r.lng("count");
        x.errorClass = r.str("error_class");
        return x;
    }

    public List<DirectorySource> sources(boolean includeRemoved) {
        List<DirectorySource> out = new ArrayList<>();
        List<Row> rows = includeRemoved ? LicensingDb.query(SELECT_ALL) : LicensingDb.query(SELECT_ACTIVE);
        for (Row r : rows) {
            out.add(mapSource(r));
        }
        return out;
    }

    public DirectorySource findByUuid(String uuid) {
        Row r = LicensingDb.queryOne(SELECT_BY_UUID, uuid);
        return r == null ? null : mapSource(r);
    }

    public List<DirectorySource> activeInDomain(long domainId) {
        List<DirectorySource> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_BY_DOMAIN, domainId)) {
            out.add(mapSource(r));
        }
        return out;
    }

    public DirectorySource insert(DirectorySource s, Long userId) {
        s.uuid = UUID.randomUUID().toString();
        s.created = Instant.now();
        s.createdBy = userId;
        s.id = LicensingDb.insert(INSERT_SOURCE, s.uuid, s.domainId, s.kind, s.tenantId, s.groupId, s.groupName, s.productKeys, s.enabled, s.created, userId);
        return s;
    }

    public void update(DirectorySource s) {
        LicensingDb.update(UPDATE_SOURCE, s.tenantId, s.groupId, s.groupName, s.productKeys, s.enabled, s.id);
    }

    public void remove(long id, Instant at) {
        LicensingDb.update(REMOVE_SOURCE, at, id);
    }

    public void saveOk(long sourceId, LocalDate day, Instant at, long count) {
        LicensingDb.update(UPSERT_OK, sourceId, day, at, count);
    }

    public void saveFailed(long sourceId, LocalDate day, Instant at, String errorClass) {
        LicensingDb.update(UPSERT_FAILED, sourceId, day, at, errorClass);
    }

    public Reading reading(long sourceId, LocalDate day) {
        Row r = LicensingDb.queryOne(SELECT_DAY, sourceId, day);
        return r == null ? null : mapReading(r);
    }

    public Reading latest(long sourceId) {
        Row r = LicensingDb.queryOne(SELECT_LATEST, sourceId);
        return r == null ? null : mapReading(r);
    }

    public Reading latestOk(long sourceId) {
        Row r = LicensingDb.queryOne(SELECT_LATEST_OK, sourceId);
        return r == null ? null : mapReading(r);
    }

    /** The newest readings first. */
    public List<Reading> recent(long sourceId, int limit) {
        List<Reading> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_RECENT, sourceId, limit)) {
            out.add(mapReading(r));
        }
        return out;
    }

    public List<Reading> range(long sourceId, LocalDate from, LocalDate to) {
        List<Reading> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_RANGE, sourceId, from, to)) {
            out.add(mapReading(r));
        }
        return out;
    }

    /** The count the evaluator uses for the day: the latest good count on or before it. Empty when the domain never had one. */
    public Optional<Reading> countForDay(long domainId, String productKey, LocalDate day) {
        Row r = LicensingDb.queryOne(SELECT_FOR_DAY, domainId, productKey, day, day);
        if (r == null) {
            return Optional.empty();
        }
        Reading x = new Reading();
        x.sourceId = r.lng("source_id", 0);
        x.day = r.date("day");
        x.count = r.lng("count");
        x.status = Reading.OK;
        return Optional.of(x);
    }

    public Set<Long> domainsWithSource(String productKey) {
        Set<Long> out = new TreeSet<>();
        for (Row r : LicensingDb.query(SELECT_DOMAINS, productKey)) {
            out.add(r.lng("domain_id", 0));
        }
        return out;
    }
}
