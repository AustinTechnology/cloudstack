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
package org.apache.cloudstack.halopsa.core;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;

import org.apache.cloudstack.halopsa.spi.AlertSilencer;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.MappingUsageChecker;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.SkuKey;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;

/**
 * No-op defaults for the SPIs a lane implements, shipped by core so every lane builds and runs alone (DESIGN section 1.4). A lane
 * provides its own bean; consumers inject the list of beans and use the first whose {@code isDefault()} is false.
 */
public final class DefaultSpi {
    private DefaultSpi() {
    }

    public static class NoAssetLinks implements AssetLinks {
        @Override
        public Optional<Long> haloAssetId(ResourceRef ref) {
            return Optional.empty();
        }

        @Override
        public void markDirty(ResourceRef ref, String reason) {
        }

        @Override
        public HaloWriteResult ensureAsset(ResourceRef ref) {
            return new HaloWriteResult(0, null, OutboxState.rejected, null, "The HaloPSA assets feature is not installed");
        }

        @Override
        public boolean isDefault() {
            return true;
        }
    }

    public static class NoTicketLinks implements TicketLinks {
        @Override
        public TicketRef openOrCorrelate(TicketIntent intent) {
            return new TicketRef(0, null);
        }

        @Override
        public void addNote(TicketRef ref, String note, boolean publicNote) {
        }

        @Override
        public void resolve(TicketRef ref, String reason) {
        }

        @Override
        public boolean isDefault() {
            return true;
        }
    }

    public static class NoBillingQuantities implements BillingQuantities {
        @Override
        public Map<SkuKey, BigDecimal> currentQuantities(long haloClientId) {
            return Collections.emptyMap();
        }

        @Override
        public boolean isDefault() {
            return true;
        }
    }

    public static class NeverSilence implements AlertSilencer {
        @Override
        public boolean isSilenced(String key) {
            return false;
        }
    }

    public static class NeverVeto implements MappingUsageChecker {
        @Override
        public boolean isUsedByAppliedBilling(long mappingId) {
            return false;
        }
    }
}
