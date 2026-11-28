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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.cloudstack.hyperv.migration.HyperVMigrationService.StorageTier;
import org.junit.Test;

public class StorageTierMatcherTest {
    @Test
    public void tagsMustAgreeAndResolve() {
        Map<Long, StorageTier> catalog = Map.of(1L, StorageTier.STANDARD_SSD, 2L, StorageTier.PREMIUM_HDD, 3L, StorageTier.STANDARD_SSD);
        assertThrows(IllegalArgumentException.class, () -> StorageTierMatcher.tier(List.of(5L), catalog));
        assertThrows(IllegalArgumentException.class, () -> StorageTierMatcher.tier(List.of(1L, 2L), catalog));
        assertEquals(StorageTier.STANDARD_SSD, StorageTierMatcher.tier(List.of(1L, 3L), catalog));
    }

    @Test
    public void noImplicitPickOrOvercommit() {
        StorageTier tier = StorageTier.STANDARD_HDD;
        UUID cluster = UUID.randomUUID();
        StorageTierMatcher.Choice a = new StorageTierMatcher.Choice(UUID.randomUUID(), UUID.randomUUID(), cluster, tier, tier, true, true, true, 100);
        StorageTierMatcher.Choice b = new StorageTierMatcher.Choice(a.pool, UUID.randomUUID(), cluster, tier, tier, true, true, true, 100);
        List<StorageTierMatcher.Choice> options = List.of(a, b);
        Map<UUID, Long> allocated = new HashMap<>();
        assertThrows(IllegalArgumentException.class, () -> StorageTierMatcher.select(tier, 60, cluster, options, null, null, allocated));
        assertEquals(a, StorageTierMatcher.select(tier, 60, cluster, options, a.pool, a.offering, allocated));
        assertThrows(IllegalArgumentException.class, () -> StorageTierMatcher.select(tier, 50, cluster, options, b.pool, b.offering, allocated));
    }
}
