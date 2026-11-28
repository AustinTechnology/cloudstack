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
package org.apache.cloudstack.halopsa.assets.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.PagedResult;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Every Halo asset of the CloudStack VM type, read in one scan ({@code GET /Asset?assettype_id=}), indexed by Halo id and by inventory number.
 * One scan gives exact lookup (the list endpoint has no documented exact filter on key fields) and drift detection for every asset. When the
 * scan is {@code incomplete} nobody may act on absence.
 */
public class HaloAssetIndex {
    private final Map<Long, JsonNode> byId = new HashMap<>();
    private final Map<String, List<JsonNode>> byInventory = new HashMap<>();
    private final boolean scanned;
    private final boolean complete;

    private HaloAssetIndex(boolean scanned, boolean complete) {
        this.scanned = scanned;
        this.complete = complete;
    }

    /** No asset type configured, so nothing could be read. */
    public static HaloAssetIndex notScanned() {
        return new HaloAssetIndex(false, false);
    }

    public static HaloAssetIndex of(List<JsonNode> rows, boolean complete, Long assetTypeId) {
        HaloAssetIndex idx = new HaloAssetIndex(true, complete);
        for (JsonNode r : rows) {
            Long id = HaloJson.idOrNull(r, "id");
            if (id == null) {
                continue;
            }
            Long type = HaloJson.idOrNull(r, "assettype_id");
            if (assetTypeId != null && type != null && !type.equals(assetTypeId)) {
                continue;
            }
            idx.byId.put(id, r);
            String inv = HaloJson.text(r, "inventory_number");
            if (inv != null && !inv.isEmpty()) {
                idx.byInventory.computeIfAbsent(inv, k -> new ArrayList<>()).add(r);
            }
        }
        return idx;
    }

    public static HaloAssetIndex scan(HaloClient client, Long assetTypeId) {
        if (assetTypeId == null) {
            return notScanned();
        }
        Map<String, String> p = new java.util.LinkedHashMap<>();
        p.put("assettype_id", String.valueOf(assetTypeId));
        p.put("includeactive", "true");
        p.put("includeinactive", "true");
        PagedResult r = client.page("Asset", p, "assets", 50, CallClass.POLL);
        return of(r.getRows(), !r.isIncomplete(), assetTypeId);
    }

    public boolean isScanned() {
        return scanned;
    }

    /** True when every page was read. */
    public boolean isComplete() {
        return scanned && complete;
    }

    public JsonNode byId(long id) {
        return byId.get(id);
    }

    public List<JsonNode> byInventory(String inventoryNumber) {
        List<JsonNode> l = byInventory.get(inventoryNumber);
        return l == null ? new ArrayList<>() : l;
    }

    public int size() {
        return byId.size();
    }
}
