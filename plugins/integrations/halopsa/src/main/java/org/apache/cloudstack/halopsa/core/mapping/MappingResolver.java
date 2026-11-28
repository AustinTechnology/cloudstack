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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.Resolution;

/**
 * Pure mapping logic (no database): validity windows, overlap detection and the resolution precedence of DESIGN section 2.1:
 * a {@code resource} row beats a {@code project} row, which beats the resource's own domain row, which beats the nearest ancestor
 * domain with a row. Windows are {@code [valid_from, valid_to)}; voided rows never count.
 */
public final class MappingResolver {
    private MappingResolver() {
    }

    /**
     * @param domainChain the resource's domain id first, then its parents up to the root
     */
    public static Optional<MappingRow> resolve(List<MappingRow> rows, ResourceRef ref, List<Long> domainChain, Instant at) {
        for (MappingRow r : rows) {
            if (r.getScope() == Scope.RESOURCE && r.isValidAt(at) && Objects.equals(r.getResourceType(), ref.getType())
                    && Objects.equals(r.getResourceUuid(), ref.getUuid())) {
                return Optional.of(r);
            }
        }
        if (ref.getProjectUuid() != null) {
            for (MappingRow r : rows) {
                if (r.getScope() == Scope.PROJECT && r.isValidAt(at) && ref.getProjectUuid().equals(r.getProjectUuid())) {
                    return Optional.of(r);
                }
            }
        }
        return nearestDomainRow(rows, domainChain, at);
    }

    /** First domain in the chain (own domain, then ancestors) with a valid domain-scope row. */
    public static Optional<MappingRow> nearestDomainRow(List<MappingRow> rows, List<Long> domainChain, Instant at) {
        for (Long d : domainChain) {
            for (MappingRow r : rows) {
                if (r.getScope() == Scope.DOMAIN && r.isValidAt(at) && d.equals(r.getDomainId())) {
                    return Optional.of(r);
                }
            }
        }
        return Optional.empty();
    }

    /** One resolution per GMT usage day {@code from..to}, evaluated at 00:00 GMT of each day (a mid-day change applies from the next day). */
    public static List<Optional<Resolution>> resolveDays(List<MappingRow> rows, ResourceRef ref, List<Long> domainChain, LocalDate from, LocalDate to) {
        List<Optional<Resolution>> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            out.add(resolve(rows, ref, domainChain, d.atStartOfDay().toInstant(ZoneOffset.UTC)).map(Resolution::new));
        }
        return out;
    }

    /** True when both rows describe the same subject (same domain, project, or resource). */
    public static boolean sameSubject(MappingRow a, MappingRow b) {
        if (a.getScope() != b.getScope()) {
            return false;
        }
        switch (a.getScope()) {
            case DOMAIN:
                return Objects.equals(a.getDomainId(), b.getDomainId());
            case PROJECT:
                return Objects.equals(a.getProjectUuid(), b.getProjectUuid());
            default:
                return Objects.equals(a.getResourceType(), b.getResourceType()) && Objects.equals(a.getResourceUuid(), b.getResourceUuid());
        }
    }

    public static boolean overlaps(MappingRow a, MappingRow b) {
        boolean aStartsBeforeBEnds = b.getValidTo() == null || a.getValidFrom().isBefore(b.getValidTo());
        boolean bStartsBeforeAEnds = a.getValidTo() == null || b.getValidFrom().isBefore(a.getValidTo());
        return aStartsBeforeBEnds && bStartsBeforeAEnds;
    }

    /** The existing non-voided row whose window overlaps the candidate for the same subject, or empty. */
    public static Optional<MappingRow> findOverlap(List<MappingRow> existing, MappingRow candidate) {
        for (MappingRow r : existing) {
            if (!r.isVoided() && r.getId() != candidate.getId() && sameSubject(r, candidate) && overlaps(r, candidate)) {
                return Optional.of(r);
            }
        }
        return Optional.empty();
    }
}
