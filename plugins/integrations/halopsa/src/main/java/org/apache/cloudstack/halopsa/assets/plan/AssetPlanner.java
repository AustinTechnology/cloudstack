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

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem.Action;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ServiceClass;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Decides, without any side effect, what the assets sync would do for every VM and every existing link (DESIGN 6). CloudStack is authoritative;
 * a destroyed VM, a VM that moved to another client and a VM that became {@code internal} or unmapped get their old asset inactivated, never
 * deleted. Absence in Halo is acted on only when the scan was complete.
 */
public final class AssetPlanner {
    /** Mapping resolution of a VM now. */
    public interface Resolver {
        Optional<Resolution> resolve(VmSnapshot vm);
    }

    /** The client's main site: the lowest active site id (DESIGN 6.2). */
    public interface Sites {
        Long mainSite(long clientId);
    }

    private AssetPlanner() {
    }

    public static List<PlanItem> plan(List<VmSnapshot> vms, boolean vmScanComplete, Resolver resolver, Sites sites, AssetTypeMap tm, HaloAssetIndex idx,
            List<AssetLink> links, Instant now) {
        Map<String, List<AssetLink>> byVm = new HashMap<>();
        for (AssetLink l : links) {
            if (VmSnapshot.TYPE.equals(l.resourceType)) {
                byVm.computeIfAbsent(l.resourceUuid, k -> new ArrayList<>()).add(l);
            }
        }
        List<PlanItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (VmSnapshot vm : vms) {
            seen.add(vm.uuid);
            planVm(out, vm, byVm.getOrDefault(vm.uuid, new ArrayList<>()), resolver, sites, tm, idx, now);
        }
        if (vmScanComplete) {
            for (Map.Entry<String, List<AssetLink>> e : byVm.entrySet()) {
                if (seen.contains(e.getKey())) {
                    continue;
                }
                for (AssetLink l : e.getValue()) {
                    if (l.isLive()) {
                        out.add(inactivate(l, tm, "VM no longer exists in CloudStack"));
                    }
                }
            }
        }
        return out;
    }

    private static void planVm(List<PlanItem> out, VmSnapshot vm, List<AssetLink> links, Resolver resolver, Sites sites, AssetTypeMap tm, HaloAssetIndex idx, Instant now) {
        Optional<Resolution> res = resolver.resolve(vm);
        if (!res.isPresent() || res.get().getServiceClass() == ServiceClass.INTERNAL) {
            boolean internal = res.isPresent();
            PlanItem skip = item(internal ? Action.SKIP_INTERNAL : Action.SKIP_UNMAPPED, vm);
            skip.reason = internal ? "class internal: no Halo asset (DESIGN P8)" : "no customer mapping: no Halo asset";
            if (internal) {
                skip.clientId = res.get().getHaloClientId();
                skip.mappingId = res.get().getMappingId();
                skip.serviceClass = res.get().getServiceClass().db();
            }
            out.add(skip);
            String why = internal ? "VM is now class internal" : "VM is no longer mapped to a client";
            for (AssetLink l : links) {
                if (l.isLive()) {
                    out.add(inactivate(l, tm, why));
                }
            }
            return;
        }
        Resolution r = res.get();
        long client = r.getHaloClientId();
        AssetLink current = null;
        for (AssetLink l : links) {
            if (l.clientId == client) {
                current = l;
            } else if (l.isLive()) {
                out.add(inactivate(l, tm, "VM moved to Halo client " + client + " (mapping " + r.getMappingId() + ")"));
            }
        }
        if (vm.isGone()) {
            if (current != null && current.isLive()) {
                out.add(inactivate(current, tm, "VM is " + vm.state));
            } else {
                PlanItem n = item(Action.NO_CHANGE, vm);
                n.clientId = client;
                n.reason = "VM is " + vm.state + "; no live asset";
                out.add(n);
            }
            return;
        }
        Long site = r.getHaloSiteId() != null ? r.getHaloSiteId() : sites.mainSite(client);
        if (current != null && (AssetLink.CONFLICT.equals(current.state) || AssetLink.ORPHANED.equals(current.state))) {
            PlanItem p = item(AssetLink.CONFLICT.equals(current.state) ? Action.CONFLICT : Action.ORPHANED, vm);
            fill(p, r, site, current);
            p.reason = current.lastError != null ? current.lastError : "link is " + current.state + "; needs an administrator (syncHaloAssets on this VM, or unlinkHaloAsset)";
            out.add(p);
            return;
        }
        Long knownId = current == null ? null : current.haloAssetId;
        JsonNode row = null;
        String adopt = null;
        if (knownId != null && idx.isScanned()) {
            row = idx.byId(knownId);
            if (row == null) {
                if (!idx.isComplete()) {
                    out.add(deferred(vm, r, site, current, "Halo asset scan incomplete: cannot tell whether asset " + knownId + " still exists"));
                    return;
                }
                PlanItem p = item(Action.ORPHANED, vm);
                fill(p, r, site, current);
                p.reason = "Halo asset " + knownId + " no longer exists or is not of the Austin Cloud VM type (not re-created automatically)";
                out.add(p);
                return;
            }
        } else if (knownId == null && idx.isScanned()) {
            List<JsonNode> hits = sameClient(idx.byInventory(vm.uuid), client);
            if (hits.size() > 1) {
                PlanItem p = item(Action.CONFLICT, vm);
                fill(p, r, site, current);
                p.reason = hits.size() + " Halo assets carry inventory number " + vm.uuid + "; resolve in Halo or use linkHaloAsset";
                out.add(p);
                return;
            }
            if (hits.size() == 1) {
                row = hits.get(0);
                knownId = HaloJson.idOrNull(row, "id");
                adopt = "adopts existing Halo asset " + knownId;
            } else if (!idx.isComplete()) {
                out.add(deferred(vm, r, site, current, "Halo asset scan incomplete: cannot tell whether an asset already exists"));
                return;
            }
        }
        AssetPayloadBuilder.Built built = AssetPayloadBuilder.active(vm, r.getServiceClass().db(), client, site, tm, knownId, now);
        PlanItem p = item(Action.CREATE, vm);
        fill(p, r, site, current);
        p.haloAssetId = knownId;
        p.payload = built.json();
        p.hash = built.hash;
        if (!tm.isConfigured()) {
            p.blocked = "Halo asset type is not configured (halopsa updateHaloAssetTypeMap, DESIGN Q6)";
        }
        if (knownId == null) {
            p.action = Action.CREATE;
            p.reason = "no Halo asset for this VM";
            out.add(p);
            return;
        }
        List<String> diffs = new ArrayList<>();
        if (adopt != null) {
            diffs.add(adopt);
        }
        if (row != null) {
            diffs.addAll(rowDifferences(row, client, site, vm.uuid));
        }
        if (current == null || current.lastHash == null || !current.lastHash.equals(built.hash)) {
            if (adopt == null) {
                diffs.add(current == null || current.lastHash == null ? "attributes never written by the plugin" : "CloudStack attributes changed");
            }
        }
        if (diffs.isEmpty()) {
            p.action = Action.NO_CHANGE;
            p.reason = "in sync";
        } else {
            p.action = Action.UPDATE;
            p.reason = String.join("; ", diffs);
        }
        out.add(p);
    }

    /**
     * Assets that carry the VM's inventory number and belong to the target client. An asset of another client is not ours to move: after a client
     * change the old asset (inactivated, same inventory number) must not be adopted under the new client.
     */
    public static List<JsonNode> sameClient(List<JsonNode> rows, long client) {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode r : rows) {
            Long c = HaloJson.idOrNull(r, "client_id");
            if (c == null || c == client) {
                out.add(r);
            }
        }
        return out;
    }

    /** How a Halo asset row differs from what CloudStack says it should be (client, site, active flag, inventory number). Empty means in sync. */
    public static List<String> rowDifferences(JsonNode row, long client, Long site, String uuid) {
        List<String> diffs = new ArrayList<>();
        Long rowClient = HaloJson.idOrNull(row, "client_id");
        if (rowClient != null && rowClient != client) {
            diffs.add("Halo client is " + rowClient + ", should be " + client);
        }
        Long rowSite = HaloJson.idOrNull(row, "site_id");
        if (site != null && rowSite != null && !rowSite.equals(site)) {
            diffs.add("Halo site is " + rowSite + ", should be " + site);
        }
        if (row.path("inactive").asBoolean(false)) {
            diffs.add("asset is inactive in Halo");
        }
        String inv = HaloJson.text(row, "inventory_number");
        if (inv != null && !inv.isEmpty() && !inv.equals(uuid)) {
            diffs.add("inventory number differs");
        }
        return diffs;
    }

    private static PlanItem item(Action a, VmSnapshot vm) {
        PlanItem p = new PlanItem(a, VmSnapshot.TYPE, vm.uuid, vm.name);
        p.domainId = vm.domainId;
        p.accountId = vm.accountId;
        return p;
    }

    private static void fill(PlanItem p, Resolution r, Long site, AssetLink link) {
        p.clientId = r.getHaloClientId();
        p.siteId = site;
        p.mappingId = r.getMappingId();
        p.serviceClass = r.getServiceClass().db();
        if (link != null) {
            p.linkId = link.id;
            p.haloAssetId = link.haloAssetId;
        }
    }

    private static PlanItem deferred(VmSnapshot vm, Resolution r, Long site, AssetLink link, String why) {
        PlanItem p = item(Action.DEFERRED, vm);
        fill(p, r, site, link);
        p.reason = why;
        return p;
    }

    private static PlanItem inactivate(AssetLink l, AssetTypeMap tm, String why) {
        PlanItem p = new PlanItem(Action.INACTIVATE, l.resourceType, l.resourceUuid, l.resourceName);
        p.domainId = l.domainId;
        p.accountId = l.accountId;
        p.clientId = l.clientId;
        p.siteId = l.siteId;
        p.haloAssetId = l.haloAssetId;
        p.linkId = l.id;
        p.mappingId = l.mappingId;
        p.reason = why;
        if (l.haloAssetId != null) {
            p.payload = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode().add(AssetPayloadBuilder.inactive(l.haloAssetId, tm)).toString();
        }
        return p;
    }
}
