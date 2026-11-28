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

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.apache.cloudstack.halopsa.billing.engine.Attribution;
import org.apache.cloudstack.halopsa.billing.engine.UsageRow;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;

/** Attributes usage through the core mapping service, at 00:00 GMT of the usage day. Results are cached for the life of one run. */
public class MappingAttribution implements Attribution {
    private final CustomerMappingService mappings;
    private final Map<String, Optional<Resolution>> cache = new HashMap<>();

    public MappingAttribution(CustomerMappingService mappings) {
        this.mappings = mappings;
    }

    @Override
    public Optional<Resolution> resolve(UsageRow row, LocalDate day) {
        String key = row.getResourceType() + "|" + row.getResourceUuid() + "|" + row.getDomainId() + "|" + row.getProjectUuid() + "|" + day;
        return cache.computeIfAbsent(key, k -> mappings.resolve(new ResourceRef(row.getResourceType(), row.getResourceUuid(), row.getDomainId() == null ? 0 : row.getDomainId(),
                row.getAccountId(), row.getProjectUuid()), day.atStartOfDay().toInstant(ZoneOffset.UTC)));
    }
}
