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
package org.apache.cloudstack.halopsa.tickets.source;

import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.Targets;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;

/** Entity lookup (VM, host, site connection) and client resolution through the dated mapping (DESIGN section 8.2). */
public class TargetsJdbc implements Targets {
    private final CustomerMappingService mapping;
    private final Supplier<Long> internalClient;

    public TargetsJdbc(CustomerMappingService mapping, Supplier<Long> internalClient) {
        this.mapping = mapping;
        this.internalClient = internalClient;
    }

    @Override
    public void enrich(Rule rule, Signal s) {
        String type = rule.getEntityType();
        if (type == null || rule.getEntityRegex() == null) {
            return;
        }
        String text = (s.getSubject() == null ? "" : s.getSubject()) + "\n" + (s.getContent() == null ? "" : s.getContent());
        String value = s.getEntityUuid();
        if (value == null) {
            Matcher m = rule.getEntityRegex().matcher(text);
            if (m.find() && m.groupCount() >= 1) {
                value = m.group(1).trim();
            }
        }
        if (value == null) {
            return;
        }
        switch (type) {
            case "vm":
                vm(s, value);
                break;
            case "host":
                host(s, value);
                break;
            case "siteconnection":
                siteConnection(s, value);
                break;
            default:
                break;
        }
    }

    private static void vm(Signal s, String value) {
        Row r = HaloDb.queryOne("SELECT v.uuid, v.name, v.domain_id, v.account_id, d.uuid AS domain_uuid FROM cloud.vm_instance v JOIN cloud.domain d ON d.id = v.domain_id "
                + "WHERE (v.uuid = ? OR v.name = ? OR v.instance_name = ?) AND v.type = 'User' ORDER BY v.removed IS NULL DESC LIMIT 1", value, value, value);
        if (r != null) {
            s.entity("vm", r.str("uuid"), r.str("name")).owner(r.lng("domain_id"), r.str("domain_uuid"), r.lng("account_id")).scope("resource", r.str("uuid")).scope("domain", r.str("domain_uuid"));
        }
    }

    private static void host(Signal s, String value) {
        Row r = HaloDb.queryOne("SELECT h.uuid, h.name FROM cloud.host h WHERE h.uuid = ? OR h.name = ? LIMIT 1", value, value);
        if (r != null) {
            s.entity("host", r.str("uuid"), r.str("name")).scope("host", r.str("uuid"));
        }
    }

    private static void siteConnection(Signal s, String value) {
        Row r = HaloDb.queryOne("SELECT c.uuid, c.name, c.domain_id, d.uuid AS domain_uuid FROM cloud.site_connection c LEFT JOIN cloud.domain d ON d.id = c.domain_id WHERE c.name = ? AND c.removed IS NULL LIMIT 1", value);
        if (r != null) {
            s.entity("siteconnection", r.str("uuid"), r.str("name")).owner(r.lng("domain_id"), r.str("domain_uuid"), null).scope("resource", r.str("uuid")).scope("domain", r.str("domain_uuid"));
        }
    }

    @Override
    public Target resolve(Rule rule, Signal s) {
        switch (rule.getClientResolution()) {
            case INTERNAL:
                Long c = internalClient.get();
                return c == null || c <= 0 ? Target.none("no internal client configured") : new Target(c, null, false, null);
            case DOMAIN:
                if (s.getDomainId() == null) {
                    return Target.none("domain not found");
                }
                return fromMapping(new ResourceRef("Domain", s.getDomainUuid() == null ? "" : s.getDomainUuid(), s.getDomainId(), 0));
            default:
                if (s.getEntityUuid() == null || s.getDomainId() == null) {
                    return Target.none("resource not found");
                }
                return fromMapping(new ResourceRef(s.getEntityType() == null ? "VirtualMachine" : "vm".equals(s.getEntityType()) ? "VirtualMachine" : s.getEntityType(), s.getEntityUuid(), s.getDomainId(),
                        s.getAccountId() == null ? 0 : s.getAccountId()));
        }
    }

    private Target fromMapping(ResourceRef ref) {
        Optional<Resolution> r = mapping.resolve(ref, Instant.now());
        if (!r.isPresent()) {
            return Target.none("no mapping for " + ref);
        }
        return new Target(r.get().getHaloClientId(), r.get().getHaloSiteId(), r.get().getServiceClass() == ServiceClass.CUSTOMER, null);
    }
}
