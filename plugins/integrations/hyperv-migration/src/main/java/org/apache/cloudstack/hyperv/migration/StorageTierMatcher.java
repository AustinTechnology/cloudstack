// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.cloudstack.hyperv.migration.HyperVMigrationService.StorageTier;

/** Inputs are read by the management service, not submitted as wizard answers. */
final class StorageTierMatcher {
    private StorageTierMatcher() { }

    static StorageTier tier(Collection<Long> tagIds, Map<Long, StorageTier> catalog) {
        EnumSet<StorageTier> mapped = EnumSet.noneOf(StorageTier.class);
        tagIds.stream().map(catalog::get).filter(Objects::nonNull).forEach(mapped::add);
        if (mapped.isEmpty()) { throw new IllegalArgumentException("The pool's storage tags are not mapped to a tier (hvmig_tier_catalog)"); }
        if (mapped.size() != 1) { throw new IllegalArgumentException("The pool's storage tags map to conflicting tiers"); }
        return mapped.iterator().next();
    }

    static final class Choice {
        final UUID pool, offering, cluster;
        final StorageTier tier;
        final boolean available, compatible, tenantAllowed;
        final long freeBytes;

        Choice(UUID pool, UUID offering, UUID cluster, StorageTier poolTier, StorageTier offeringTier,
               boolean available, boolean compatible, boolean tenantAllowed, long freeBytes) {
            this.pool = Objects.requireNonNull(pool);
            this.offering = Objects.requireNonNull(offering);
            this.cluster = Objects.requireNonNull(cluster);
            this.tier = Objects.requireNonNull(poolTier);
            this.compatible = compatible && poolTier == offeringTier;
            this.available = available;
            this.tenantAllowed = tenantAllowed;
            this.freeBytes = freeBytes;
        }
    }

    /** Consume plan-local capacity once per disk; repeat against fresh authoritative data at cutover/finalize. */
    static Choice select(StorageTier source, long bytes, UUID cluster, List<Choice> choices, UUID poolPick, UUID offeringPick,
                         Map<UUID, Long> allocated) {
        if (source == null || bytes <= 0 || (poolPick == null) != (offeringPick == null)) {
            throw new IllegalArgumentException("Choose storage for a disk with a known tier and size");
        }
        List<Choice> eligible = choices.stream().filter(c -> c.cluster.equals(cluster) && c.tier == source && c.tenantAllowed && c.available && c.compatible
                && c.freeBytes >= bytes && allocated.getOrDefault(c.pool, 0L) <= c.freeBytes - bytes
                && (poolPick == null || (poolPick.equals(c.pool) && offeringPick.equals(c.offering)))).collect(Collectors.toList());
        if (eligible.isEmpty()) { throw new IllegalArgumentException("No eligible pool and offering match this disk"); }
        if (eligible.size() != 1) { throw new IllegalArgumentException("Choose a specific pool and offering for this disk"); }
        Choice result = eligible.get(0);
        allocated.merge(result.pool, bytes, Math::addExact);
        return result;
    }
}
