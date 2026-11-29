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
package org.apache.cloudstack.halopsa.assets.store;

import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;

/** Persistence of {@code halo_asset_link}. The sync engine only talks to this interface, so tests run it in memory. */
public interface AssetLinkStore {
    List<AssetLink> all();

    List<AssetLink> forResource(String type, String uuid);

    AssetLink findByUuid(String linkUuid);

    /** The link of the plan item's resource and client, created in state {@code pending} when it does not exist yet. */
    AssetLink ensureLink(PlanItem item);

    /** Records a verified write: the Halo asset id, the new state and the payload hash. Clears the dirty flag. */
    void recordSynced(long linkId, Long haloAssetId, String state, String hash, Long siteId, Long mappingId, String resourceName);

    /** Changes the state and stores the error text ({@code null} clears it). */
    void setState(long linkId, String state, String error);

    /** Adopts an existing Halo asset (admin action): sets the id and marks the link pending so the next sync updates it. */
    void adopt(long linkId, long haloAssetId);

    void remove(long linkId);

    void markDirty(String type, String uuid, String reason);

    void clearDirty(String type, String uuid);

    List<String> dirtyResourceUuids(String type);

    Map<String, Long> countByState();
}
