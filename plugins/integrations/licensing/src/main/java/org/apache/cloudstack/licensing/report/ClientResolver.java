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

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.report.ReportBuilder.DomainRef;
import org.apache.cloudstack.licensing.report.ReportBuilder.Directory;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.Domain;
import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;

/**
 * Domain to Halo client for the report, at one instant (DESIGN 8.1: {@code CustomerMappingService} at the period end; unmapped domains are shown by their
 * own name). HaloPSA's mapping service lives in HaloPSA's own module context, which Licensing's context does not see, so unless a build exposes it as an
 * optional bean the same dated domain rows are read from {@code halo_customer_mapping} with the same nearest-ancestor rule. Neither source present means every
 * domain is shown by name.
 */
public class ClientResolver {
    static final String MAPPING_TABLE = "SELECT COUNT(*) AS n FROM information_schema.TABLES WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME = 'halo_customer_mapping'";
    static final String MAPPINGS = "SELECT halo_client_id, halo_client_name, domain_id, service_class, valid_from, valid_to FROM cloud.halo_customer_mapping "
            + "WHERE scope = 'domain' AND voided = 0 ORDER BY id";
    private static final int MAX_DEPTH = 32;

    @Autowired(required = false)
    private CustomerMappingService mapping;
    @Inject
    private DomainDao domainDao;

    private static final class MapRow {
        long clientId;
        String clientName;
        long domainId;
        String serviceClass;
        Instant from;
        Instant to;

        boolean validAt(Instant at) {
            return !at.isBefore(from) && (to == null || at.isBefore(to));
        }
    }

    /** A directory that answers for {@code at}; it reads the mapping table once. */
    public Directory at(Instant at) {
        List<MapRow> rows = mapping == null ? readRows() : new ArrayList<>();
        Map<Long, DomainRef> cache = new HashMap<>();
        return id -> cache.computeIfAbsent(id, k -> resolve(k, at, rows));
    }

    private List<MapRow> readRows() {
        List<MapRow> out = new ArrayList<>();
        Row t = LicensingDb.queryOne(MAPPING_TABLE);
        if (t == null || t.lng("n", 0) == 0) {
            return out;
        }
        for (Row r : LicensingDb.query(MAPPINGS)) {
            MapRow m = new MapRow();
            m.clientId = r.lng("halo_client_id", 0);
            m.clientName = r.str("halo_client_name");
            m.domainId = r.lng("domain_id", 0);
            m.serviceClass = r.str("service_class");
            m.from = r.instant("valid_from");
            m.to = r.instant("valid_to");
            out.add(m);
        }
        return out;
    }

    private DomainRef resolve(long id, Instant at, List<MapRow> rows) {
        DomainVO d = domainDao.findByIdIncludingRemoved(id);
        DomainRef ref = new DomainRef(id, d == null ? "domain#" + id : d.getName());
        ref.root = id == Domain.ROOT_DOMAIN;
        if (mapping != null && d != null) {
            Optional<Resolution> r = mapping.resolve(new ResourceRef("Domain", d.getUuid(), id, 0L), at);
            if (r.isPresent()) {
                ref.clientId = r.get().getHaloClientId();
                ref.clientName = r.get().getRow().getHaloClientName();
                ref.serviceClass = r.get().getServiceClass().name().toLowerCase().replace('_', '-');
            }
            return ref;
        }
        Long cur = id;
        int guard = 0;
        while (cur != null && guard++ < MAX_DEPTH) {
            for (MapRow m : rows) {
                if (m.domainId == cur && m.validAt(at)) {
                    ref.clientId = m.clientId;
                    ref.clientName = m.clientName;
                    ref.serviceClass = m.serviceClass;
                    return ref;
                }
            }
            DomainVO c = domainDao.findByIdIncludingRemoved(cur);
            cur = c == null ? null : c.getParent();
        }
        return ref;
    }
}
