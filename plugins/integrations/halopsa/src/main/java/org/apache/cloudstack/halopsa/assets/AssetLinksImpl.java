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
package org.apache.cloudstack.halopsa.assets;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.ResourceRef;

/** The assets lane's implementation of the {@link AssetLinks} SPI (provisioning calls {@code ensureAsset} after a deploy). */
public class AssetLinksImpl implements AssetLinks {
    @Inject
    private AssetWiring wiring;

    @Override
    public Optional<Long> haloAssetId(ResourceRef ref) {
        for (AssetLink l : wiring.store().forResource(ref.getType(), ref.getUuid())) {
            if (l.isLive() && l.haloAssetId != null) {
                return Optional.of(l.haloAssetId);
            }
        }
        return Optional.empty();
    }

    @Override
    public void markDirty(ResourceRef ref, String reason) {
        wiring.store().markDirty(ref.getType(), ref.getUuid(), reason);
    }

    @Override
    public HaloWriteResult ensureAsset(ResourceRef ref) {
        if (wiring.engine().mode() == org.apache.cloudstack.halopsa.spi.Mode.OFF) {
            return new HaloWriteResult(0, null, OutboxState.rejected, null, "halopsa.assets.mode is off");
        }
        List<PlanItem> items = wiring.engine().plan(Collections.singleton(ref.getUuid()), true);
        wiring.engine().apply(items, null);
        for (PlanItem p : items) {
            if (p.action.writes()) {
                OutboxState st = p.outboxState == null ? OutboxState.rejected : OutboxState.valueOf(p.outboxState);
                return new HaloWriteResult(p.outboxId == null ? 0 : p.outboxId, null, st, p.haloAssetId, p.outcome);
            }
        }
        return new HaloWriteResult(0, null, OutboxState.no_change, null, items.isEmpty() ? "VM not found" : items.get(0).reason);
    }
}
