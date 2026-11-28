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
package org.apache.cloudstack.halopsa.core.mapping;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.MappingUsageChecker;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.domain.dao.DomainDetailsDao;
import com.cloud.exception.InvalidParameterValueException;

/**
 * The dated customer mapping (DESIGN section 2.1). Rows are never edited: they are ended (a {@code valid_to}) or voided. No overlapping windows
 * for one subject; many subjects may map to one client; one subject maps to at most one client at a time. Every change is recorded in
 * {@code halo_history} and mirrors the current domain-level client id into the {@code halo.client.id} domain detail (one way, P13).
 */
public class MappingServiceImpl implements CustomerMappingService {
    private static final Logger LOG = LogManager.getLogger(MappingServiceImpl.class);
    /** The domain detail Site Connections declares and nothing reads; the plugin only mirrors into it. */
    public static final String MIRROR_KEY = "halo.client.id";
    private static final long CACHE_MS = 30_000L;

    @Inject
    private DomainDao domainDao;
    @Inject
    private DomainDetailsDao domainDetailsDao;
    @Inject
    private HistoryService history;
    @Inject
    private List<MappingUsageChecker> usageCheckers;

    private volatile List<MappingRow> cache;
    private volatile long cachedAt;

    public void invalidate() {
        cache = null;
    }

    /** All rows (including ended and voided), oldest first. */
    public List<MappingRow> allRows() {
        List<MappingRow> c = cache;
        if (c != null && System.currentTimeMillis() - cachedAt < CACHE_MS) {
            return c;
        }
        List<MappingRow> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_customer_mapping ORDER BY id")) {
            out.add(toRow(r));
        }
        cache = Collections.unmodifiableList(out);
        cachedAt = System.currentTimeMillis();
        return cache;
    }

    static MappingRow toRow(Row r) {
        return new MappingRow().setId(r.lng("id", 0)).setUuid(r.str("uuid")).setHaloClientId(r.lng("halo_client_id", 0)).setHaloClientName(r.str("halo_client_name"))
                .setScope(Scope.valueOf(r.str("scope").toUpperCase())).setDomainId(r.lng("domain_id")).setDomainUuid(r.str("domain_uuid"))
                .setProjectUuid(r.str("project_uuid")).setResourceType(r.str("resource_type")).setResourceUuid(r.str("resource_uuid"))
                .setServiceClass(ServiceClass.fromDb(r.str("service_class"))).setBillable(r.bool("billable")).setHaloSiteId(r.lng("halo_site_id"))
                .setHaloRecurringInvoiceId(r.lng("halo_recurring_invoice_id")).setValidFrom(r.instant("valid_from")).setValidTo(r.instant("valid_to"))
                .setVoided(r.bool("voided")).setNote(r.str("note"));
    }

    /** The domain and its ancestors, own domain first. */
    List<Long> domainChain(long domainId) {
        List<Long> chain = new ArrayList<>();
        Long cur = domainId;
        int guard = 0;
        while (cur != null && guard++ < 32) {
            chain.add(cur);
            DomainVO d = domainDao.findById(cur);
            cur = d == null ? null : d.getParent();
        }
        return chain;
    }

    // ------------------------------------------------------------------ CustomerMappingService

    @Override
    public Optional<Resolution> resolve(ResourceRef ref, Instant at) {
        return MappingResolver.resolve(allRows(), ref, domainChain(ref.getDomainId()), at).map(Resolution::new);
    }

    @Override
    public List<Optional<Resolution>> resolveDays(ResourceRef ref, LocalDate from, LocalDate to) {
        return MappingResolver.resolveDays(allRows(), ref, domainChain(ref.getDomainId()), from, to);
    }

    @Override
    public List<MappingRow> forClient(long haloClientId, Instant at) {
        List<MappingRow> out = new ArrayList<>();
        for (MappingRow r : allRows()) {
            if (r.getHaloClientId() == haloClientId && r.isValidAt(at)) {
                out.add(r);
            }
        }
        return out;
    }

    @Override
    public Set<Long> clientsForDomain(long domainId, Instant at) {
        Set<Long> out = new HashSet<>();
        MappingResolver.nearestDomainRow(allRows(), domainChain(domainId), at).ifPresent(r -> {
            if (r.getServiceClass() == ServiceClass.CUSTOMER) {
                out.add(r.getHaloClientId());
            }
        });
        return out;
    }

    // ------------------------------------------------------------------ changes

    /** Validates a candidate row (client, subject, window, overlap) and returns it with defaults applied; throws InvalidParameterValueException. */
    public MappingRow validate(MappingRow row) {
        if (row.getHaloClientId() <= 0) {
            throw new InvalidParameterValueException("A mapping needs a Halo client id; subjects with no Halo client get no row");
        }
        if (row.getScope() == null) {
            throw new InvalidParameterValueException("scope is required (domain, project or resource)");
        }
        switch (row.getScope()) {
            case DOMAIN:
                if (row.getDomainId() == null) {
                    throw new InvalidParameterValueException("A domain mapping needs a domain");
                }
                break;
            case PROJECT:
                if (StringUtils.isBlank(row.getProjectUuid())) {
                    throw new InvalidParameterValueException("A project mapping needs a project");
                }
                break;
            default:
                if (StringUtils.isAnyBlank(row.getResourceType(), row.getResourceUuid())) {
                    throw new InvalidParameterValueException("A resource mapping needs a resource type and uuid");
                }
        }
        if (row.getValidFrom() == null) {
            throw new InvalidParameterValueException("validfrom is required");
        }
        if (row.getValidTo() != null && !row.getValidTo().isAfter(row.getValidFrom())) {
            throw new InvalidParameterValueException("validto must be after validfrom");
        }
        Optional<MappingRow> clash = MappingResolver.findOverlap(allRows(), row);
        if (clash.isPresent()) {
            throw new InvalidParameterValueException("The window overlaps existing mapping " + clash.get().getUuid() + " (to Halo client "
                    + clash.get().getHaloClientId() + ") for the same subject; end that row first");
        }
        return row;
    }

    public MappingRow create(MappingRow row, Long userId) {
        invalidate();
        validate(row);
        String uuid = UUID.randomUUID().toString();
        row.setUuid(uuid);
        String name = row.getHaloClientName();
        if (StringUtils.isBlank(name)) {
            Row c = HaloDb.queryOne("SELECT name FROM cloud.halo_client_cache WHERE halo_client_id = ?", row.getHaloClientId());
            name = c == null ? null : c.str("name");
        }
        long id = HaloDb.insert("INSERT INTO cloud.halo_customer_mapping (uuid, provider_id, halo_client_id, halo_client_name, scope, domain_id, domain_uuid, project_uuid, resource_type, "
                + "resource_uuid, service_class, billable, halo_site_id, halo_recurring_invoice_id, valid_from, valid_to, created_by, created, note) "
                + "VALUES (?,(SELECT id FROM cloud.halo_provider WHERE removed IS NULL AND enabled = 1 ORDER BY id LIMIT 1),?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                uuid, row.getHaloClientId(), name, row.getScope().name().toLowerCase(), row.getDomainId(), row.getDomainUuid(), row.getProjectUuid(), row.getResourceType(),
                row.getResourceUuid(), row.getServiceClass().db(), row.isBillable(), row.getHaloSiteId(), row.getHaloRecurringInvoiceId(), row.getValidFrom(),
                row.getValidTo(), userId, Instant.now(), StringUtils.abbreviate(row.getNote(), 1000));
        row.setId(id);
        invalidate();
        record(row, "Mapping created", describe(row) + " from " + row.getValidFrom(), userId);
        mirror(row);
        return row;
    }

    /** Ends the row at {@code at} (exclusive): a later row can start at that instant. */
    public MappingRow end(String uuid, Instant at, Long userId) {
        MappingRow row = require(uuid);
        if (row.isVoided()) {
            throw new InvalidParameterValueException("Mapping " + uuid + " is void");
        }
        if (row.getValidTo() != null) {
            throw new InvalidParameterValueException("Mapping " + uuid + " is already ended");
        }
        if (!at.isAfter(row.getValidFrom())) {
            throw new InvalidParameterValueException("The end must be after the row's start (" + row.getValidFrom() + ")");
        }
        HaloDb.update("UPDATE cloud.halo_customer_mapping SET valid_to = ?, ended_by = ?, ended = ? WHERE uuid = ? AND valid_to IS NULL", at, userId, Instant.now(), uuid);
        invalidate();
        MappingRow after = require(uuid);
        record(after, "Mapping ended", describe(after) + " ended at " + at, userId);
        mirror(after);
        return after;
    }

    /** Voids a row created in error. Refused when an applied billing line used it. */
    public MappingRow voidRow(String uuid, String reason, Long userId) {
        MappingRow row = require(uuid);
        if (row.isVoided()) {
            throw new InvalidParameterValueException("Mapping " + uuid + " is already void");
        }
        if (StringUtils.isBlank(reason)) {
            throw new InvalidParameterValueException("A reason is required to void a mapping");
        }
        for (MappingUsageChecker c : usageCheckers) {
            if (c.isUsedByAppliedBilling(row.getId())) {
                throw new InvalidParameterValueException("Mapping " + uuid + " was used by an applied billing line and cannot be voided; end it instead");
            }
        }
        HaloDb.update("UPDATE cloud.halo_customer_mapping SET voided = 1, voided_by = ?, voided_reason = ? WHERE uuid = ?", userId, StringUtils.abbreviate(reason, 500), uuid);
        invalidate();
        MappingRow after = require(uuid);
        record(after, "Mapping voided", describe(after) + ": " + reason, userId);
        mirror(after);
        return after;
    }

    public MappingRow require(String uuid) {
        invalidate();
        for (MappingRow r : allRows()) {
            if (r.getUuid().equals(uuid)) {
                return r;
            }
        }
        throw new InvalidParameterValueException("Unknown HaloPSA customer mapping " + uuid);
    }

    private static String describe(MappingRow r) {
        String subject = r.getScope() == Scope.DOMAIN ? "domain " + r.getDomainUuid() : r.getScope() == Scope.PROJECT ? "project " + r.getProjectUuid()
                : r.getResourceType() + " " + r.getResourceUuid();
        return subject + " -> Halo client " + r.getHaloClientId() + " (" + r.getServiceClass().db() + ", billable=" + (r.isBillable() ? 1 : 0) + ")";
    }

    private void record(MappingRow row, String type, String text, Long userId) {
        history.record("Mapping", row.getUuid(), Feature.CORE, type, text, userId, null);
        if (row.getScope() == Scope.DOMAIN && row.getDomainUuid() != null) {
            history.record("Domain", row.getDomainUuid(), Feature.CORE, type, text, userId, null);
        } else if (row.getScope() == Scope.RESOURCE) {
            history.record(row.getResourceType(), row.getResourceUuid(), Feature.CORE, type, text, userId, null);
        }
    }

    /**
     * One-way mirror (DESIGN P13): the domain's current domain-scope client id goes into the {@code halo.client.id} domain detail and the detail is
     * cleared when no row is current. Nothing in the plugin reads it back.
     */
    private void mirror(MappingRow changed) {
        if (changed.getScope() != Scope.DOMAIN || changed.getDomainId() == null) {
            return;
        }
        try {
            Instant now = Instant.now();
            Long current = null;
            for (MappingRow r : allRows()) {
                if (r.getScope() == Scope.DOMAIN && changed.getDomainId().equals(r.getDomainId()) && r.isValidAt(now)) {
                    current = r.getHaloClientId();
                }
            }
            long domainId = changed.getDomainId();
            if (current == null) {
                domainDetailsDao.removeDetail(domainId, MIRROR_KEY);
            } else {
                domainDetailsDao.addDetail(domainId, MIRROR_KEY, Long.toString(current), true);
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not mirror the Halo client id of domain {} into {}: {}", changed.getDomainUuid(), MIRROR_KEY, e.getMessage());
        }
    }
}
