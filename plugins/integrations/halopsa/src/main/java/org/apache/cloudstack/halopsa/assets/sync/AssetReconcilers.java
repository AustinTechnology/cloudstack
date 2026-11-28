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
package org.apache.cloudstack.halopsa.assets.sync;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.plan.AssetPlanner;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.Reconciler;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The read-before-write and readback of the asset writes (DESIGN section 4). {@code before} turns a create into an update when the asset
 * already exists, and into no change when Halo already matches. A POST that failed ambiguously is never blindly retried: the next attempt
 * re-reads here first.
 */
public final class AssetReconcilers {
    private AssetReconcilers() {
    }

    /** Create or update of the plugin-owned fields of a VM asset. */
    public static class Upsert implements Reconciler {
        private final PlanItem item;
        private final AssetLink link;
        private final Long assetTypeId;

        public Upsert(PlanItem item, AssetLink link, Long assetTypeId) {
            this.item = item;
            this.link = link;
            this.assetTypeId = assetTypeId;
        }

        @Override
        public Before before(HaloClient client) {
            Long id = item.haloAssetId;
            JsonNode row = null;
            if (id != null) {
                row = client.getById("Asset", id, null, CallClass.WRITE);
                if (row == null) {
                    return new Before(Before.Action.NO_CHANGE, "Halo asset " + id + " no longer exists; not re-created (orphaned)", null);
                }
            } else {
                Map<String, String> p = new LinkedHashMap<>();
                p.put("inventory_number", item.resourceUuid);
                p.put("includeactive", "true");
                p.put("includeinactive", "true");
                if (assetTypeId != null) {
                    p.put("assettype_id", String.valueOf(assetTypeId));
                }
                PagedResult r = client.page("Asset", p, "assets", 50, CallClass.WRITE);
                int hits = 0;
                List<JsonNode> same = new java.util.ArrayList<>();
                for (JsonNode a : r.getRows()) {
                    if (item.resourceUuid.equals(HaloJson.text(a, "inventory_number"))) {
                        same.add(a);
                    }
                }
                for (JsonNode a : AssetPlanner.sameClient(same, item.clientId)) {
                    hits++;
                    row = a;
                }
                if (r.isIncomplete()) {
                    return new Before(Before.Action.NO_CHANGE, "Halo asset search incomplete; nothing written", null);
                }
                if (hits > 1) {
                    return new Before(Before.Action.NO_CHANGE, hits + " Halo assets carry inventory number " + item.resourceUuid + "; nothing written", null);
                }
                if (hits == 0) {
                    return new Before(Before.Action.CREATE, "would create asset (type " + assetTypeId + ", client " + item.clientId + ", site " + item.siteId + ")", null);
                }
                id = HaloJson.idOrNull(row, "id");
            }
            List<String> diffs = AssetPlanner.rowDifferences(row, item.clientId, item.siteId, item.resourceUuid);
            boolean hashSame = link != null && link.lastHash != null && link.lastHash.equals(item.hash);
            if (diffs.isEmpty() && hashSame && item.haloAssetId != null) {
                return new Before(Before.Action.NO_CHANGE, "no change", id);
            }
            if (!hashSame) {
                diffs.add(link == null || link.lastHash == null ? "attributes never written by the plugin" : "CloudStack attributes changed");
            }
            return new Before(Before.Action.UPDATE, "would update asset " + id + ": " + String.join("; ", diffs), id);
        }

        @Override
        public After after(HaloClient client, JsonNode response) {
            Long id = HaloJson.idOrNull(response, "id");
            if (id == null) {
                id = item.haloAssetId;
            }
            if (id == null) {
                return new After(false, "Halo returned no asset id", null);
            }
            JsonNode row = client.getById("Asset", id, null, CallClass.WRITE);
            if (row == null) {
                return new After(false, "asset " + id + " not found after the write", id);
            }
            List<String> diffs = AssetPlanner.rowDifferences(row, item.clientId, item.siteId, item.resourceUuid);
            String inv = HaloJson.text(row, "inventory_number");
            if (inv == null || inv.isEmpty()) {
                diffs.add("inventory number not set");
            }
            return diffs.isEmpty() ? new After(true, "", id) : new After(false, String.join("; ", diffs), id);
        }
    }

    /** Inactivation: the asset must end up inactive. Never a delete. */
    public static class Inactivate implements Reconciler {
        private final long assetId;

        public Inactivate(long assetId) {
            this.assetId = assetId;
        }

        @Override
        public Before before(HaloClient client) {
            JsonNode row = client.getById("Asset", assetId, null, CallClass.WRITE);
            if (row == null) {
                return new Before(Before.Action.NO_CHANGE, "Halo asset " + assetId + " no longer exists; nothing to inactivate", assetId);
            }
            if (row.path("inactive").asBoolean(false)) {
                return new Before(Before.Action.NO_CHANGE, "asset " + assetId + " is already inactive", assetId);
            }
            return new Before(Before.Action.UPDATE, "would inactivate asset " + assetId, assetId);
        }

        @Override
        public After after(HaloClient client, JsonNode response) {
            JsonNode row = client.getById("Asset", assetId, null, CallClass.WRITE);
            if (row == null) {
                return new After(false, "asset " + assetId + " not found after the write", assetId);
            }
            return row.path("inactive").asBoolean(false) ? new After(true, "", assetId) : new After(false, "asset is still active in Halo", assetId);
        }
    }
}
