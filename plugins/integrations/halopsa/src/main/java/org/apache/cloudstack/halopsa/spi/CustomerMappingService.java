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
package org.apache.cloudstack.halopsa.spi;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Dated Halo client mapping (DESIGN section 2.1). Resolution precedence at instant t: {@code resource} row, then {@code project} row,
 * then the resource's own domain row, then the nearest ancestor domain with a row. An empty result means <em>unmapped</em>: no
 * asset, no billing detail beyond an {@code excluded_reason=unmapped} row, no resource-scoped ticket.
 */
public interface CustomerMappingService {

    Optional<Resolution> resolve(ResourceRef ref, Instant at);

    /**
     * Resolution for each GMT usage day {@code from..to} inclusive, each evaluated at {@code 00:00 GMT} of the day (DESIGN rule 5: a mid-day
     * change takes effect from the next usage day). The list has one entry per day, in order, with an empty Optional for unmapped days.
     */
    List<Optional<Resolution>> resolveDays(ResourceRef ref, LocalDate from, LocalDate to);

    /** Rows of the client valid at {@code at}, any scope. */
    List<MappingRow> forClient(long haloClientId, Instant at);

    /**
     * Halo clients of class {@code customer} mapped to the domain: the domain's own row, else the nearest ancestor domain that has a valid row
     * (the same walk as resolution, so a child domain never inherits a sibling's or a further ancestor's client). For the customer portal scope rules.
     */
    Set<Long> clientsForDomain(long domainId, Instant at);
}
