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
package org.apache.cloudstack.halopsa.billing;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.apache.cloudstack.halopsa.billing.engine.DomainAttribution;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;

/** Domain attribution through the customer mapping: the domain's own row, else the nearest ancestor's (the same walk as for CloudStack resources). */
public class MappingDomainAttribution implements DomainAttribution {
    private final CustomerMappingService mappings;

    public MappingDomainAttribution(CustomerMappingService mappings) {
        this.mappings = mappings;
    }

    @Override
    public Optional<Resolution> resolve(long domainId, Instant at) {
        return mappings.resolve(new ResourceRef("Domain", String.valueOf(domainId), domainId, 0), at);
    }

    @Override
    public Set<Long> domainsOf(long haloClientId, Instant at) {
        Set<Long> out = new TreeSet<>();
        for (MappingRow r : mappings.forClient(haloClientId, at)) {
            if (r.getScope() == MappingRow.Scope.DOMAIN && r.getDomainId() != null) {
                out.add(r.getDomainId());
            }
        }
        return out;
    }
}
