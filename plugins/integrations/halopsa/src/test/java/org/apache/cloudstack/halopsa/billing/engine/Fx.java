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
package org.apache.cloudstack.halopsa.billing.engine;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.halopsa.core.mapping.MappingResolver;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;

/** Test fixtures shared by the engine tests. */
final class Fx {
    static long ids = 0;

    private Fx() {
    }

    static Instant at(String day) {
        return LocalDate.parse(day).atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    static MappingRow domain(long domainId, long client, String from, String to) {
        return new MappingRow().setId(++ids).setUuid("m" + ids).setScope(Scope.DOMAIN).setDomainId(domainId).setHaloClientId(client).setHaloClientName("Client " + client)
                .setValidFrom(from.contains("T") ? Instant.parse(from) : at(from)).setValidTo(to == null ? null : to.contains("T") ? Instant.parse(to) : at(to));
    }

    static MappingRow vmRow(String uuid, long client, ServiceClass cls, boolean billable, String from) {
        return new MappingRow().setId(++ids).setUuid("m" + ids).setScope(Scope.RESOURCE).setResourceType("VirtualMachine").setResourceUuid(uuid).setHaloClientId(client)
                .setHaloClientName("Client " + client).setServiceClass(cls).setBillable(billable).setValidFrom(at(from));
    }

    /** Attribution through the real core resolver with a flat domain chain. */
    static Attribution attribution(MappingRow... rows) {
        List<MappingRow> list = new ArrayList<>(Arrays.asList(rows));
        return (r, day) -> MappingResolver.resolve(list, new ResourceRef(r.getResourceType(), r.getResourceUuid(), r.getDomainId(), r.getAccountId()),
                Collections.singletonList(r.getDomainId()), day.atStartOfDay().toInstant(ZoneOffset.UTC)).map(org.apache.cloudstack.halopsa.spi.Resolution::new);
    }

    static Sku sku(long id, Sku.Source src, Sku.Model model, Sku.Rounding rounding, long item) {
        return new Sku().setId(id).setUuid("s" + id).setName(src.name()).setSource(src).setModel(model).setRounding(rounding).setHaloItemId(item).setValidFrom(Instant.EPOCH);
    }

    /** A full-day allocated-VM row. */
    static UsageRow vm(String day, String uuid, long domain, long cpu, long memMb, double hours) {
        return new UsageRow().setUsageType(UsageRow.ALLOCATED_VM).setStart(at(day)).setHours(hours).setCpu(cpu).setMemoryMb(memMb).setResourceType("VirtualMachine")
                .setResourceUuid(uuid).setVmUuid(uuid).setDomainId(domain).setDomainUuid("d" + domain).setAccountId(domain * 10).setHypervisor("External");
    }

    static UsageRow backup(String day, String uuid, long domain, long gib, double hours) {
        return new UsageRow().setUsageType(UsageRow.BACKUP).setStart(at(day)).setHours(hours).setSizeBytes(gib * 1024L * 1024L * 1024L).setResourceType("VirtualMachine")
                .setResourceUuid(uuid).setVmUuid(uuid).setDomainId(domain).setDomainUuid("d" + domain).setAccountId(domain * 10);
    }

    static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    static ClientSkuQty find(List<ClientSkuQty> l, long client, long sku) {
        for (ClientSkuQty q : l) {
            if (q.getHaloClientId() == client && q.getSku().getId() == sku) {
                return q;
            }
        }
        return null;
    }

    static int cmp(BigDecimal a, String b) {
        return a.compareTo(new BigDecimal(b));
    }
}
