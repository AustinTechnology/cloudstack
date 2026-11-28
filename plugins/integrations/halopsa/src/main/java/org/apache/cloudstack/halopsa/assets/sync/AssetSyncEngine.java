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

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.AssetPlanner;
import org.apache.cloudstack.halopsa.assets.plan.HaloAssetIndex;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem.Action;
import org.apache.cloudstack.halopsa.assets.store.AssetLinkStore;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloBudgetException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.Resolution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The assets sync (DESIGN 6): read CloudStack and Halo, plan every create/update/inactivate, and apply the plan through the outbox writer.
 * {@link #plan} reads only. {@link #apply} writes only through {@code HaloWriter}, so the global and feature modes decide whether anything
 * reaches Halo (dry-run stores the outbox row with the would-do text and sends nothing).
 */
public class AssetSyncEngine {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HaloClient client;
    private final HaloWriter writer;
    private final FeatureModes modes;
    private final CustomerMappingService mappings;
    private final HistoryService history;
    private final HaloAlerts alerts;
    private final HaloMetrics metrics;
    private final AssetLinkStore store;
    private final VmSource source;
    private final Supplier<AssetTypeMap> typeMap;
    private Supplier<Instant> clock = Instant::now;

    public AssetSyncEngine(HaloClient client, HaloWriter writer, FeatureModes modes, CustomerMappingService mappings, HistoryService history, HaloAlerts alerts,
            HaloMetrics metrics, AssetLinkStore store, VmSource source, Supplier<AssetTypeMap> typeMap) {
        this.client = client;
        this.writer = writer;
        this.modes = modes;
        this.mappings = mappings;
        this.history = history;
        this.alerts = alerts;
        this.metrics = metrics;
        this.store = store;
        this.source = source;
        this.typeMap = typeMap;
    }

    /** Overrides the clock used for mapping resolution (tests, and the dry-run evidence tool that evaluates the mapping as at its start date). */
    public AssetSyncEngine withClock(Supplier<Instant> c) {
        this.clock = c;
        return this;
    }

    public Mode mode() {
        return modes.modeFor(Feature.ASSETS);
    }

    /**
     * Reads CloudStack, the links and the Halo assets of the CloudStack type, and returns what a sync would do. No write of any kind.
     *
     * @param only            VM uuids to restrict the plan to, or {@code null} for every VM (links of selected VMs that vanished from CloudStack are inactivated too)
     * @param retryBroken     treat orphaned and conflict links of the selected VMs as new (an administrator asked for this VM explicitly)
     */
    public List<PlanItem> plan(Set<String> only, boolean retryBroken) {
        AssetTypeMap tm = typeMap.get();
        List<VmSnapshot> vms = new ArrayList<>();
        for (VmSnapshot vm : source.listVms()) {
            if (only == null || only.contains(vm.uuid)) {
                vms.add(vm);
            }
        }
        List<AssetLink> links = new ArrayList<>();
        for (AssetLink l : store.all()) {
            if (only != null && !only.contains(l.resourceUuid)) {
                continue;
            }
            if (retryBroken && (AssetLink.ORPHANED.equals(l.state) || AssetLink.CONFLICT.equals(l.state))) {
                l.state = AssetLink.PENDING;
                l.haloAssetId = null;
                l.lastError = null;
            }
            links.add(l);
        }
        boolean providerOk = client.isConfigured();
        HaloAssetIndex idx = providerOk ? HaloAssetIndex.scan(client, tm.isConfigured() ? tm.assetTypeId : null) : HaloAssetIndex.notScanned();
        Instant now = clock.get();
        SiteCache sites = new SiteCache();
        AssetPlanner.Resolver resolver = vm -> mappings.resolve(new ResourceRef(VmSnapshot.TYPE, vm.uuid, vm.domainId, vm.accountId, vm.projectUuid), now);
        List<PlanItem> items = AssetPlanner.plan(vms, true, resolver, providerOk ? sites : c -> null, tm, idx, links, now);
        for (PlanItem p : items) {
            if (p.action.writes() && p.blocked == null && !providerOk) {
                p.blocked = "no enabled HaloPSA provider";
            }
        }
        return items;
    }

    /** Caches the main site per client for one plan. A failed read leaves the site out of the payload (a partial update keeps Halo's value). */
    private class SiteCache implements AssetPlanner.Sites {
        private final Map<Long, Long> cache = new HashMap<>();
        private final Set<Long> failed = new HashSet<>();

        @Override
        public Long mainSite(long clientId) {
            if (cache.containsKey(clientId) || failed.contains(clientId)) {
                return cache.get(clientId);
            }
            try {
                Map<String, String> p = new LinkedHashMap<>();
                p.put("client_id", String.valueOf(clientId));
                PagedResult r = client.page("Site", p, "sites", 0, CallClass.POLL);
                Long best = null;
                for (JsonNode s : r.getRows()) {
                    Long id = HaloJson.idOrNull(s, "id");
                    Long c = HaloJson.idOrNull(s, "client_id");
                    if (id != null && (c == null || c == clientId) && !s.path("inactive").asBoolean(false) && (best == null || id < best)) {
                        best = id;
                    }
                }
                cache.put(clientId, best);
                return best;
            } catch (HaloBudgetException e) {
                throw e;
            } catch (HaloApiException e) {
                failed.add(clientId);
                return null;
            }
        }
    }

    /** Applies a plan through the outbox writer. In {@code dryrun} mode rows are recorded and nothing is sent. */
    public void apply(List<PlanItem> items, Long userId) {
        Mode mode = mode();
        if (mode == Mode.OFF) {
            throw new IllegalStateException("halopsa.assets.mode is off");
        }
        AssetTypeMap tm = typeMap.get();
        for (PlanItem p : items) {
            try {
                applyOne(p, tm, mode, userId);
            } catch (HaloBudgetException e) {
                throw e;
            } catch (HaloApiException e) {
                p.outcome = "Halo read failed: " + e.getMessage();
            }
        }
        publishMetrics(items);
    }

    private void applyOne(PlanItem p, AssetTypeMap tm, Mode mode, Long userId) {
        switch (p.action) {
            case ORPHANED:
            case CONFLICT:
                if (p.linkId != null) {
                    store.setState(p.linkId, p.action == Action.ORPHANED ? AssetLink.ORPHANED : AssetLink.CONFLICT, p.reason);
                    alerts.raiseOnTransition("asset." + p.resourceUuid, HaloAlerts.State.FAULT, "Halo asset " + p.action.name().toLowerCase() + ": " + p.resourceName, p.reason);
                }
                return;
            case NO_CHANGE:
                if (p.linkId != null) {
                    alerts.raiseOnTransition("asset." + p.resourceUuid, HaloAlerts.State.OK, "Halo asset in sync: " + p.resourceName, "The asset of " + p.resourceName + " is in sync again.");
                }
                return;
            case CREATE:
            case UPDATE:
                upsert(p, tm, userId);
                return;
            case INACTIVATE:
                inactivate(p, tm, userId);
                return;
            default:
                return;
        }
    }

    private ResourceRef ref(PlanItem p) {
        return new ResourceRef(p.resourceType, p.resourceUuid, p.domainId, p.accountId);
    }

    private void upsert(PlanItem p, AssetTypeMap tm, Long userId) {
        if (p.blocked != null) {
            p.outcome = "blocked: " + p.blocked;
            return;
        }
        AssetLink link = store.ensureLink(p);
        HaloWriteIntent intent = new HaloWriteIntent(Feature.ASSETS, p.action == Action.CREATE ? "ASSET_CREATE" : "ASSET_UPDATE", "asset:" + p.resourceUuid + ":" + p.clientId,
                "POST", "Asset", p.payload, new AssetReconcilers.Upsert(p, link, tm.assetTypeId), "Asset", p.haloAssetId).byUser(userId);
        HaloWriteResult r = writer.submit(intent);
        p.outboxId = r.getOutboxId() == 0 ? null : r.getOutboxId();
        p.outboxState = r.getState().name();
        p.outcome = r.getMessage();
        OutboxState st = r.getState();
        if ((st == OutboxState.verified || st == OutboxState.no_change) && r.getHaloObjectId() != null) {
            p.haloAssetId = r.getHaloObjectId();
            store.recordSynced(link.id, r.getHaloObjectId(), AssetLink.ACTIVE, p.hash, p.siteId, p.mappingId, p.resourceName);
            if (st == OutboxState.verified) {
                history.record(ref(p), Feature.ASSETS, "Asset", (p.action == Action.CREATE ? "Created" : "Updated") + " Halo asset " + r.getHaloObjectId() + " (" + p.reason + ")", userId, p.outboxId);
            }
        } else if (st == OutboxState.no_change && p.haloAssetId != null) {
            store.setState(link.id, AssetLink.ORPHANED, r.getMessage());
            alerts.raiseOnTransition("asset." + p.resourceUuid, HaloAlerts.State.FAULT, "Halo asset orphaned: " + p.resourceName, r.getMessage());
            history.record(ref(p), Feature.ASSETS, "Asset", "Halo asset " + p.haloAssetId + " is gone: " + r.getMessage(), userId, p.outboxId);
        } else if (st == OutboxState.rejected || st == OutboxState.unknown || st == OutboxState.no_change) {
            store.setState(link.id, link.state, r.getMessage());
        }
    }

    private void inactivate(PlanItem p, AssetTypeMap tm, Long userId) {
        if (p.haloAssetId == null) {
            if (mode() == Mode.LIVE && p.linkId != null) {
                store.setState(p.linkId, AssetLink.INACTIVE, null);
            }
            p.outcome = "no Halo asset was ever created: link only";
            return;
        }
        HaloWriteIntent intent = new HaloWriteIntent(Feature.ASSETS, "ASSET_INACTIVATE", "assetinactive:" + p.resourceUuid + ":" + p.clientId, "POST", "Asset", p.payload,
                new AssetReconcilers.Inactivate(p.haloAssetId), "Asset", p.haloAssetId).byUser(userId);
        HaloWriteResult r = writer.submit(intent);
        p.outboxId = r.getOutboxId() == 0 ? null : r.getOutboxId();
        p.outboxState = r.getState().name();
        p.outcome = r.getMessage();
        if ((r.getState() == OutboxState.verified || r.getState() == OutboxState.no_change) && p.linkId != null) {
            store.setState(p.linkId, AssetLink.INACTIVE, null);
            history.record(ref(p), Feature.ASSETS, "Asset", "Inactivated Halo asset " + p.haloAssetId + " (" + p.reason + ")", userId, p.outboxId);
        } else if ((r.getState() == OutboxState.rejected || r.getState() == OutboxState.unknown) && p.linkId != null) {
            AssetLink l = null;
            for (AssetLink x : store.forResource(p.resourceType, p.resourceUuid)) {
                if (x.id == p.linkId) {
                    l = x;
                }
            }
            store.setState(p.linkId, l == null ? AssetLink.ACTIVE : l.state, r.getMessage());
        }
    }

    private void publishMetrics(List<PlanItem> items) {
        if (metrics == null) {
            return;
        }
        Map<String, Long> states = store.countByState();
        for (String s : new String[] {AssetLink.PENDING, AssetLink.ACTIVE, AssetLink.INACTIVE, AssetLink.CONFLICT, AssetLink.ORPHANED}) {
            metrics.gauge("halopsa_asset_links", states.getOrDefault(s, 0L), "state", s);
        }
        long unmapped = 0;
        long internal = 0;
        for (PlanItem p : items) {
            if (p.action == Action.SKIP_UNMAPPED) {
                unmapped++;
            } else if (p.action == Action.SKIP_INTERNAL) {
                internal++;
            }
        }
        metrics.gauge("halopsa_unmapped_resources", unmapped, "type", VmSnapshot.TYPE);
        metrics.gauge("halopsa_internal_resources", internal, "type", VmSnapshot.TYPE);
    }

    /** One full pass: plan, then apply when the mode allows. Returns the summary stored as the stream cursor. */
    public String syncAll() {
        List<PlanItem> items = plan(null, false);
        if (mode() != Mode.OFF) {
            apply(items, null);
        }
        return summary(items);
    }

    /** Syncs a set of VMs (dirty flags). Clears the flag of every VM that was handled; a deferred or blocked VM stays dirty for the next run. */
    public String syncSome(Set<String> uuids) {
        List<PlanItem> items = plan(uuids, false);
        if (mode() != Mode.OFF) {
            apply(items, null);
        }
        Set<String> deferred = new HashSet<>();
        for (PlanItem p : items) {
            if (p.action == Action.DEFERRED || p.blocked != null) {
                deferred.add(p.resourceUuid);
            }
        }
        for (String u : uuids) {
            if (!deferred.contains(u)) {
                store.clearDirty(VmSnapshot.TYPE, u);
            }
        }
        return summary(items);
    }

    public static String summary(List<PlanItem> items) {
        Map<Action, Integer> counts = new EnumMap<>(Action.class);
        for (PlanItem p : items) {
            counts.merge(p.action, 1, Integer::sum);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("at", Instant.now().toString());
        for (Map.Entry<Action, Integer> e : counts.entrySet()) {
            m.put(e.getKey().name().toLowerCase(), e.getValue());
        }
        try {
            return MAPPER.writeValueAsString(m);
        } catch (java.io.IOException e) {
            return "{}";
        }
    }

    /** Resolution of one VM now, for the UI and for single-VM sync. */
    public Optional<Resolution> resolve(VmSnapshot vm) {
        return mappings.resolve(new ResourceRef(VmSnapshot.TYPE, vm.uuid, vm.domainId, vm.accountId, vm.projectUuid), clock.get());
    }
}
