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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.framework.messagebus.MessageBus;
import org.apache.cloudstack.framework.messagebus.MessageSubscriber;
import org.apache.cloudstack.halopsa.assets.api.command.LinkHaloAssetCmd;
import org.apache.cloudstack.halopsa.assets.api.command.ListHaloAssetLinksCmd;
import org.apache.cloudstack.halopsa.assets.api.command.ListHaloAssetStatusCmd;
import org.apache.cloudstack.halopsa.assets.api.command.ListHaloAssetTypeMapCmd;
import org.apache.cloudstack.halopsa.assets.api.command.SyncHaloAssetsCmd;
import org.apache.cloudstack.halopsa.assets.api.command.UnlinkHaloAssetCmd;
import org.apache.cloudstack.halopsa.assets.api.command.UpdateHaloAssetTypeMapCmd;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetLinkResponse;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetPlanResponse;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetStatusResponse;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetTypeMapResponse;
import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.sync.AssetSyncEngine;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.cloudstack.halopsa.spi.SyncScheduler;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.ManagerBase;
import com.cloud.vm.UserVmVO;
import com.cloud.vm.VirtualMachineManager;
import com.cloud.vm.dao.UserVmDao;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * HaloPSA assets manager (DESIGN 6): CloudStack VMs to Halo assets, CloudStack authoritative. Owns the assets schema file, the reconcile and
 * dirty streams, the VM lifecycle subscription and the assets commands. Everything is off until {@code halopsa.assets.mode} is changed.
 */
public class HaloAssetManagerImpl extends ManagerBase implements HaloAssetService, Configurable {
    private static final Logger LOG = LogManager.getLogger(HaloAssetManagerImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CATEGORY = "Advanced";
    public static final String STREAM_RECONCILE = "assets.reconcile";
    public static final String STREAM_DIRTY = "assets.dirty";
    private static final int DIRTY_BATCH = 50;
    private static final long DEFAULT_RECONCILE_S = 21600;
    private static final long DEFAULT_DIRTY_S = 120;

    public static final ConfigKey<String> AssetsMode = new ConfigKey<>(CATEGORY, String.class, "halopsa.assets.mode", "off",
            "HaloPSA assets mode: off, dryrun (record outbox rows, send nothing) or live. The effective mode is the lower of this and halopsa.write.mode.", true);
    public static final ConfigKey<Integer> ReconcileInterval = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.assets.reconcile.interval", "21600",
            "Seconds between full HaloPSA asset reconcile scans", true);
    public static final ConfigKey<Integer> DirtyInterval = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.assets.dirty.interval", "120",
            "Seconds between syncs of VMs whose lifecycle changed", true);

    @Inject
    private AssetWiring wiring;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private HaloClient haloClient;
    @Inject
    private CustomerMappingService mappings;
    @Inject
    private HistoryService history;
    @Inject
    private MessageBus messageBus;
    @Inject
    private UserVmDao userVmDao;
    @Inject
    private DomainDao domainDao;
    @Inject
    private AccountManager accountManager;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        messageBus.subscribe(VirtualMachineManager.Topics.VM_LIFECYCLE_STATE, new MessageSubscriber() {
            @Override
            public void onPublishMessage(String senderAddress, String subject, Object args) {
                // only sets a flag: the dirty stream does the work
                if (args instanceof Map) {
                    Object id = ((Map<?, ?>) args).get(ApiConstants.INSTANCE_ID);
                    if (id instanceof Number) {
                        wiring.dirtyVmIds().add(((Number) id).longValue());
                    }
                }
            }
        });
        return true;
    }

    @Override
    public boolean start() {
        scheduler.register(STREAM_RECONCILE, () -> Duration.ofSeconds(value(ReconcileInterval, DEFAULT_RECONCILE_S)), ctx -> {
            if (wiring.engine().mode() == Mode.OFF || !haloClient.isConfigured()) {
                return;
            }
            ctx.setCursor(wiring.engine().syncAll());
        });
        scheduler.register(STREAM_DIRTY, () -> Duration.ofSeconds(value(DirtyInterval, DEFAULT_DIRTY_S)), ctx -> {
            Set<String> uuids = new HashSet<>(wiring.store().dirtyResourceUuids(VmSnapshot.TYPE));
            List<Long> ids = new ArrayList<>(wiring.dirtyVmIds());
            wiring.dirtyVmIds().removeAll(ids);
            for (Long id : ids) {
                UserVmVO vm = userVmDao.findByIdIncludingRemoved(id);
                if (vm != null) {
                    uuids.add(vm.getUuid());
                }
            }
            if (uuids.isEmpty() || wiring.engine().mode() == Mode.OFF || !haloClient.isConfigured()) {
                return;
            }
            Set<String> batch = new HashSet<>();
            for (String u : uuids) {
                if (batch.size() < DIRTY_BATCH) {
                    batch.add(u);
                }
            }
            ctx.setCursor(wiring.engine().syncSome(batch));
        });
        return true;
    }

    private static long value(ConfigKey<Integer> k, long dflt) {
        return k.value() == null ? dflt : k.value();
    }

    @Override
    public String getConfigComponentName() {
        return "HaloPsaAssets";
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {AssetsMode, ReconcileInterval, DirtyInterval};
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> l = new ArrayList<>();
        l.add(ListHaloAssetLinksCmd.class);
        l.add(SyncHaloAssetsCmd.class);
        l.add(LinkHaloAssetCmd.class);
        l.add(UnlinkHaloAssetCmd.class);
        l.add(ListHaloAssetTypeMapCmd.class);
        l.add(UpdateHaloAssetTypeMapCmd.class);
        l.add(ListHaloAssetStatusCmd.class);
        return l;
    }

    // ------------------------------------------------------------------ helpers

    private static Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private boolean isRootAdmin() {
        return accountManager.isRootAdmin(caller().getId());
    }

    private static Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(callerUserId(), caller().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    /** Root admin: all. Domain Admin: their domain tree. User: their own account. */
    private boolean visible(AssetLink l) {
        if (isRootAdmin()) {
            return true;
        }
        Account a = caller();
        if (accountManager.isNormalUser(a.getId())) {
            return l.accountId == a.getId();
        }
        return l.domainId == a.getDomainId() || domainDao.isChildDomain(a.getDomainId(), l.domainId);
    }

    private UserVmVO vm(String uuid) {
        UserVmVO vm = userVmDao.findByUuid(uuid);
        if (vm == null) {
            throw new InvalidParameterValueException("Unknown virtual machine " + uuid);
        }
        return vm;
    }

    // ------------------------------------------------------------------ commands

    @Override
    public List<HaloAssetLinkResponse> listLinks(String resourceId, String state, Long haloClientId) {
        List<HaloAssetLinkResponse> out = new ArrayList<>();
        for (AssetLink l : wiring.store().all()) {
            if (resourceId != null && !resourceId.equals(l.resourceUuid) || state != null && !state.equalsIgnoreCase(l.state) || haloClientId != null && haloClientId != l.clientId
                    || !visible(l)) {
                continue;
            }
            HaloAssetLinkResponse r = new HaloAssetLinkResponse();
            r.setId(l.uuid);
            r.setResourceType(l.resourceType);
            r.setResourceId(l.resourceUuid);
            r.setResourceName(l.resourceName);
            r.setHaloClientId(l.clientId);
            r.setHaloSiteId(l.siteId);
            r.setHaloAssetId(l.haloAssetId);
            r.setState(l.state);
            r.setDirty(l.dirty);
            r.setDirtyReason(l.dirtyReason);
            r.setLastSynced(date(l.lastSynced));
            r.setLastError(isRootAdmin() ? l.lastError : null);
            r.setCreated(date(l.created));
            r.setDeactivated(date(l.deactivated));
            out.add(r);
        }
        return out;
    }

    @Override
    public List<HaloAssetPlanResponse> sync(String resourceId, boolean dryRun) {
        Set<String> only = null;
        if (StringUtils.isNotBlank(resourceId)) {
            only = new HashSet<>();
            only.add(vm(resourceId).getUuid());
        }
        if (!dryRun && wiring.engine().mode() == Mode.OFF) {
            throw new InvalidParameterValueException("halopsa.assets.mode is off: set it to dryrun or live first, or run with dryrun=true to see the plan");
        }
        List<PlanItem> items;
        try {
            items = wiring.engine().plan(only, only != null);
            if (!dryRun) {
                wiring.engine().apply(items, callerUserId());
            }
        } catch (HaloApiException e) {
            throw new com.cloud.utils.exception.CloudRuntimeException("Halo read failed: " + e.getMessage());
        }
        event(EVENT_SYNC, (dryRun ? "Planned" : "Applied") + " the HaloPSA asset sync for " + (only == null ? "all virtual machines" : resourceId) + ": " + AssetSyncEngine.summary(items));
        List<HaloAssetPlanResponse> out = new ArrayList<>();
        for (PlanItem p : items) {
            HaloAssetPlanResponse r = new HaloAssetPlanResponse();
            r.setAction(p.action.name().toLowerCase());
            r.setResourceType(p.resourceType);
            r.setResourceId(p.resourceUuid);
            r.setResourceName(p.resourceName);
            r.setHaloClientId(p.clientId);
            r.setHaloSiteId(p.siteId);
            r.setHaloAssetId(p.haloAssetId);
            r.setServiceClass(p.serviceClass);
            r.setReason(p.reason);
            r.setBlocked(p.blocked);
            r.setPayload(p.payload);
            r.setOutboxState(p.outboxState);
            r.setOutboxId(p.outboxId);
            r.setOutcome(p.outcome);
            out.add(r);
        }
        return out;
    }

    @Override
    public void link(String resourceId, long haloAssetId) {
        UserVmVO vm = vm(resourceId);
        Optional<Resolution> res = mappings.resolve(new ResourceRef(VmSnapshot.TYPE, vm.getUuid(), vm.getDomainId(), vm.getAccountId()), Instant.now());
        if (!res.isPresent() || res.get().getServiceClass() == ServiceClass.INTERNAL) {
            throw new InvalidParameterValueException("The VM has no customer mapping (or is class internal): it gets no Halo asset");
        }
        JsonNode asset;
        try {
            asset = haloClient.getById("Asset", haloAssetId, null, CallClass.INTERACTIVE);
        } catch (HaloApiException e) {
            throw new com.cloud.utils.exception.CloudRuntimeException("Halo read failed: " + e.getMessage());
        }
        if (asset == null) {
            throw new InvalidParameterValueException("Halo asset " + haloAssetId + " does not exist");
        }
        Long assetClient = HaloJson.idOrNull(asset, "client_id");
        if (assetClient == null || assetClient != res.get().getHaloClientId()) {
            throw new InvalidParameterValueException("Halo asset " + haloAssetId + " belongs to client " + assetClient + ", but the VM is mapped to client " + res.get().getHaloClientId());
        }
        PlanItem p = new PlanItem(PlanItem.Action.UPDATE, VmSnapshot.TYPE, vm.getUuid(), vm.getHostName());
        p.clientId = res.get().getHaloClientId();
        p.mappingId = res.get().getMappingId();
        p.domainId = vm.getDomainId();
        p.accountId = vm.getAccountId();
        AssetLink l = wiring.store().ensureLink(p);
        wiring.store().adopt(l.id, haloAssetId);
        ResourceRef ref = new ResourceRef(VmSnapshot.TYPE, vm.getUuid(), vm.getDomainId(), vm.getAccountId());
        history.record(ref, Feature.ASSETS, "Asset", "Linked to existing Halo asset " + haloAssetId, callerUserId(), null);
        event(EVENT_LINK, "Linked VM " + vm.getUuid() + " to Halo asset " + haloAssetId);
    }

    @Override
    public void unlink(String linkId) {
        AssetLink l = wiring.store().findByUuid(linkId);
        if (l == null) {
            throw new InvalidParameterValueException("Unknown asset link " + linkId);
        }
        wiring.store().remove(l.id);
        history.record(VmSnapshot.TYPE, l.resourceUuid, Feature.ASSETS, "Asset", "Unlinked Halo asset " + l.haloAssetId + " (client " + l.clientId + "); the Halo asset was left untouched", callerUserId(), null);
        event(EVENT_UNLINK, "Unlinked Halo asset " + l.haloAssetId + " from " + l.resourceUuid);
    }

    private HaloAssetTypeMapResponse toResponse(AssetTypeMap m) {
        HaloAssetTypeMapResponse r = new HaloAssetTypeMapResponse();
        r.setResourceType(VmSnapshot.TYPE);
        r.setAssetTypeId(m.assetTypeId);
        r.setKeyFieldId(m.keyFieldId);
        r.setFieldMap(m.fieldMapJson());
        r.setInactiveStatusId(m.inactiveStatusId);
        r.setEnabled(m.enabled);
        r.setConfigured(m.isConfigured());
        return r;
    }

    @Override
    public HaloAssetTypeMapResponse getTypeMap() {
        return toResponse(wiring.typeMaps().load());
    }

    @Override
    public HaloAssetTypeMapResponse updateTypeMap(Long assetTypeId, Long keyFieldId, String fieldMap, Long inactiveStatusId, Boolean enabled) {
        AssetTypeMap m = wiring.typeMaps().load();
        if (assetTypeId != null) {
            m.assetTypeId = assetTypeId <= 0 ? null : assetTypeId;
        }
        if (keyFieldId != null) {
            m.keyFieldId = keyFieldId <= 0 ? null : keyFieldId;
        }
        if (inactiveStatusId != null) {
            m.inactiveStatusId = inactiveStatusId <= 0 ? null : inactiveStatusId;
        }
        if (fieldMap != null) {
            try {
                m.fieldMap = AssetTypeMap.parseFieldMap(fieldMap);
            } catch (IllegalArgumentException e) {
                throw new InvalidParameterValueException(e.getMessage());
            }
        }
        if (enabled != null) {
            m.enabled = enabled;
        }
        if (m.enabled && m.assetTypeId == null) {
            throw new InvalidParameterValueException("Set assettypeid before enabling the asset sync");
        }
        wiring.typeMaps().save(VmSnapshot.TYPE, m);
        event(EVENT_TYPEMAP, "Updated the HaloPSA asset type mapping (type " + m.assetTypeId + ", enabled " + m.enabled + ")");
        return toResponse(m);
    }

    @Override
    public HaloAssetStatusResponse status() {
        HaloAssetStatusResponse r = new HaloAssetStatusResponse();
        r.setId("assets");
        r.setMode(wiring.engine().mode().name().toLowerCase());
        r.setTypeConfigured(wiring.typeMaps().load().isConfigured());
        r.setProviderConfigured(haloClient.isConfigured());
        r.setLinksByState(json(wiring.store().countByState()));
        r.setDirty(wiring.store().dirtyResourceUuids(VmSnapshot.TYPE).size() + wiring.dirtyVmIds().size());
        Row c = HaloDb.queryOne("SELECT * FROM cloud.halo_sync_cursor WHERE stream = ?", STREAM_RECONCILE);
        if (c != null) {
            r.setLastRun(date(c.instant("last_run")));
            r.setLastSuccess(date(c.instant("last_success")));
            r.setLastError(c.str("last_error"));
            r.setConsecutiveFailures(c.integer("consecutive_failures", 0));
            r.setLastSummary(c.str("cursor_value"));
        }
        Map<String, Long> outbox = new LinkedHashMap<>();
        for (Row o : HaloDb.query("SELECT state, COUNT(*) AS n FROM cloud.halo_outbox WHERE feature = 'assets' GROUP BY state ORDER BY state")) {
            outbox.put(o.str("state"), o.lng("n", 0));
        }
        r.setOutboxStates(json(outbox));
        return r;
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (java.io.IOException e) {
            return "{}";
        }
    }
}
