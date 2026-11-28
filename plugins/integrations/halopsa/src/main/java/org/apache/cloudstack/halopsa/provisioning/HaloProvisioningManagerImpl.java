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
package org.apache.cloudstack.halopsa.provisioning;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.framework.messagebus.MessageBus;
import org.apache.cloudstack.framework.messagebus.MessageSubscriber;
import org.apache.cloudstack.halopsa.core.HaloConfig;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.apache.cloudstack.halopsa.provisioning.api.command.ApproveHaloOrderCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.CancelHaloOrderCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.CreateHaloOrderCatalogItemCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.DeleteHaloOrderCatalogItemCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.ListHaloOrderCatalogCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.ListHaloOrdersCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.RetryHaloOrderStepCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.RollbackHaloOrderCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.UpdateHaloOrderCatalogItemCmd;
import org.apache.cloudstack.halopsa.provisioning.api.command.UpdateHaloOrderPlanCmd;
import org.apache.cloudstack.halopsa.provisioning.api.response.HaloOrderCatalogResponse;
import org.apache.cloudstack.halopsa.provisioning.api.response.HaloOrderResponse;
import org.apache.cloudstack.halopsa.provisioning.exec.ApproveOutcome;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderLineRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.SyncScheduler;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.ManagerBase;
import com.cloud.vm.VirtualMachineManager;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * HaloPSA provisioning manager (DESIGN 9): order to deploy. Owns the provisioning schema file, the three streams (Halo sales order poll, step executor,
 * lifecycle scan) and the ten commands. {@code halopsa.provisioning.mode} is off until changed; only {@code live} creates CloudStack resources.
 */
public class HaloProvisioningManagerImpl extends ManagerBase implements HaloProvisioningService, Configurable {
    private static final Logger LOG = LogManager.getLogger(HaloProvisioningManagerImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CATEGORY = "Advanced";
    public static final String STREAM_POLL = "halo.salesorders";
    public static final String STREAM_EXECUTOR = "provisioning.executor";
    public static final String STREAM_LIFECYCLE = "provisioning.lifecycle";
    private static final long LIFECYCLE_EVENT_GAP_MS = 30000;

    public static final ConfigKey<String> ProvisioningMode = new ConfigKey<>(CATEGORY, String.class, "halopsa.provisioning.mode", "off",
            "HaloPSA provisioning mode: off, dryrun (detect, plan and validate orders; create nothing) or live (approved orders create CloudStack resources). Halo writes also need halopsa.write.mode live.", true);
    public static final ConfigKey<Boolean> RequireApproval = new ConfigKey<>(CATEGORY, Boolean.class, "halopsa.provisioning.require.approval", "true",
            "A root admin approves the deploy plan of each order. false deploys approved Halo orders automatically (in live mode).", true);
    public static final ConfigKey<String> ApprovalRule = new ConfigKey<>(CATEGORY, String.class, "halopsa.provisioning.approval.rule", "quote.approvalstate=2 AND so.status IN (0)",
            "What counts as approved in Halo: terms joined by AND over quote.approvalstate, quote.status, so.status, so.open_status, each as =N or IN (a,b).", true);
    public static final ConfigKey<Boolean> SoStatusWriteback = new ConfigKey<>(CATEGORY, Boolean.class, "halopsa.provisioning.so.status.writeback", "false",
            "Write the Halo sales order status back (In Progress at start, Ready to Invoice at completion). Off until the write is proven.", true);
    public static final ConfigKey<Long> SoStatusInProgress = new ConfigKey<>(CATEGORY, Long.class, "halopsa.provisioning.so.status.inprogress", "4",
            "Halo sales order status (Lookup 34) written when an order starts", true);
    public static final ConfigKey<Long> SoStatusReady = new ConfigKey<>(CATEGORY, Long.class, "halopsa.provisioning.so.status.ready", "7",
            "Halo sales order status (Lookup 34) written when an order completes", true);
    public static final ConfigKey<Integer> JobTimeout = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.provisioning.job.timeout.seconds", "1800",
            "Seconds to wait for one CloudStack job of an order before the step is marked failed (retry then reads the job again)", true);
    public static final ConfigKey<Integer> ExecutorInterval = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.provisioning.executor.interval", "15",
            "Seconds between steps of running orders", true);
    public static final ConfigKey<Integer> LifecycleInterval = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.provisioning.lifecycle.interval", "600",
            "Seconds between looks at the VMs of finished orders (destroyed, stopped, scaled)", true);
    public static final ConfigKey<String> ComponentItems = new ConfigKey<>(CATEGORY, String.class, "halopsa.provisioning.component.items", "565=vcpu,566=ramgb,567=ssdgb,568=splavcpu,569=ipv4",
            "Halo catalogue items that bill components of a VM (item=kind, kinds vcpu, ramgb, ssdgb, splavcpu, ipv4): compared with the plan, never provisioned on their own", true);
    public static final ConfigKey<Integer> MaxPerLine = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.provisioning.max.vms.per.line", "20",
            "The most VMs one order line may ask for", true);
    public static final ConfigKey<Integer> LimitsHeadroom = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.provisioning.limits.headroom.percent", "-1",
            "-1 leaves CloudStack's default limits on a new account; n >= 0 sets its instance, vCPU, memory and storage limits to the first order plus n percent", true);
    public static final ConfigKey<String> ParentDomain = new ConfigKey<>(CATEGORY, String.class, "halopsa.provisioning.parent.domain", "",
            "Uuid of the parent for domains created for new clients; empty means ROOT", true);
    public static final ConfigKey<String> AccountRole = new ConfigKey<>(CATEGORY, String.class, "halopsa.provisioning.account.role", "Domain Admin",
            "Role of the account created for a new client", true);
    public static final ConfigKey<Integer> CapacityThreshold = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.provisioning.capacity.threshold.percent", "90",
            "An order is refused when zone memory would pass this percentage", true);

    @Inject
    private ProvisioningWiring wiring;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private CustomerMappingService mappings;
    @Inject
    private MessageBus messageBus;
    @Inject
    private AccountManager accountManager;

    private final AtomicLong lastLifecycleKick = new AtomicLong();

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        messageBus.subscribe(VirtualMachineManager.Topics.VM_LIFECYCLE_STATE, new MessageSubscriber() {
            @Override
            public void onPublishMessage(String senderAddress, String subject, Object args) {
                long now = System.currentTimeMillis();
                long last = lastLifecycleKick.get();
                if (now - last > LIFECYCLE_EVENT_GAP_MS && lastLifecycleKick.compareAndSet(last, now)) {
                    scheduler.runNow(STREAM_LIFECYCLE);
                }
            }
        });
        return true;
    }

    @Override
    public boolean start() {
        scheduler.register(STREAM_POLL, () -> Duration.ofSeconds(HaloConfig.PollSalesOrders.value() == null ? 300 : HaloConfig.PollSalesOrders.value()), ctx -> {
            if (mode() == Mode.OFF) {
                return;
            }
            ctx.setCursor(wiring.engine().poll());
        });
        scheduler.register(STREAM_EXECUTOR, () -> Duration.ofSeconds(ExecutorInterval.value() == null ? 15 : ExecutorInterval.value()), ctx -> {
            if (mode() == Mode.LIVE) {
                ctx.setCursor(wiring.engine().advanceAll() + " orders at " + Instant.now());
            }
        });
        scheduler.register(STREAM_LIFECYCLE, () -> Duration.ofSeconds(LifecycleInterval.value() == null ? 600 : LifecycleInterval.value()), ctx -> {
            if (mode() != Mode.OFF) {
                ctx.setCursor(wiring.engine().lifecycleScan() + " changes at " + Instant.now());
            }
        });
        return true;
    }

    private static Mode mode() {
        return Mode.parse(ProvisioningMode.value(), Mode.OFF);
    }

    @Override
    public String getConfigComponentName() {
        return "HaloPsaProvisioning";
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {ProvisioningMode, RequireApproval, ApprovalRule, SoStatusWriteback, SoStatusInProgress, SoStatusReady, JobTimeout, ExecutorInterval, LifecycleInterval,
            ComponentItems, MaxPerLine, LimitsHeadroom, ParentDomain, AccountRole, CapacityThreshold};
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> l = new ArrayList<>();
        l.add(ListHaloOrderCatalogCmd.class);
        l.add(CreateHaloOrderCatalogItemCmd.class);
        l.add(UpdateHaloOrderCatalogItemCmd.class);
        l.add(DeleteHaloOrderCatalogItemCmd.class);
        l.add(ListHaloOrdersCmd.class);
        l.add(UpdateHaloOrderPlanCmd.class);
        l.add(ApproveHaloOrderCmd.class);
        l.add(RetryHaloOrderStepCmd.class);
        l.add(RollbackHaloOrderCmd.class);
        l.add(CancelHaloOrderCmd.class);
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

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (java.io.IOException e) {
            return "{}";
        }
    }

    /** CloudStack's own exceptions for the API: a refused state or an unreadable Halo is the caller's to fix, not an internal error. */
    private <T> T guard(java.util.function.Supplier<T> body) {
        try {
            return body.get();
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new InvalidParameterValueException(e.getMessage());
        } catch (HaloApiException e) {
            throw new com.cloud.utils.exception.CloudRuntimeException("Halo read failed: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ catalogue

    private HaloOrderCatalogResponse toResponse(CatalogItem c, List<String> warnings) {
        HaloOrderCatalogResponse r = new HaloOrderCatalogResponse();
        r.setId(c.uuid);
        r.setHaloItemId(c.haloItemId);
        r.setKind(c.kind);
        r.setZoneId(c.zoneUuid);
        r.setServiceOfferingId(c.serviceOfferingUuid);
        r.setDiskOfferingId(c.diskOfferingUuid);
        r.setTemplateId(c.templateUuid);
        r.setNetworkOfferingId(c.networkOfferingUuid);
        r.setVpcOfferingId(c.vpcOfferingUuid);
        r.setDefaults(c.defaults == null || c.defaults.isEmpty() ? null : json(c.defaults));
        r.setEnabled(c.enabled);
        if (warnings != null && !warnings.isEmpty()) {
            r.setWarnings(String.join("; ", warnings));
        }
        return r;
    }

    @Override
    public List<HaloOrderCatalogResponse> listCatalog(String id) {
        List<HaloOrderCatalogResponse> out = new ArrayList<>();
        for (CatalogItem c : wiring.store().catalog()) {
            if (id == null || id.equals(c.uuid)) {
                out.add(toResponse(c, null));
            }
        }
        return out;
    }

    private static String clean(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private static void validKind(String kind) {
        if (!CatalogItem.VM.equals(kind) && !CatalogItem.NETWORK.equals(kind) && !CatalogItem.VPC.equals(kind) && !CatalogItem.PUBLIC_IP.equals(kind) && !CatalogItem.VOLUME.equals(kind)) {
            throw new InvalidParameterValueException("kind must be vm, network, vpc, public_ip or volume");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> parseDefaults(String defaults) {
        Map<String, String> m = new LinkedHashMap<>();
        if (clean(defaults) == null) {
            return m;
        }
        try {
            Map<String, Object> raw = MAPPER.readValue(defaults, Map.class);
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                m.put(e.getKey().toLowerCase(), String.valueOf(e.getValue()));
            }
        } catch (java.io.IOException e) {
            throw new InvalidParameterValueException("defaults must be a JSON object of key=value parameters: " + e.getMessage());
        }
        return m;
    }

    @Override
    public HaloOrderCatalogResponse createCatalogItem(long haloItemId, String kind, String zoneId, String serviceOfferingId, String diskOfferingId, String templateId, String networkOfferingId,
            String vpcOfferingId, String defaults, Boolean enabled) {
        validKind(kind);
        for (CatalogItem x : wiring.store().catalog()) {
            if (x.haloItemId == haloItemId) {
                throw new InvalidParameterValueException("Halo item " + haloItemId + " is already mapped (row " + x.uuid + ")");
            }
        }
        CatalogItem c = new CatalogItem();
        c.haloItemId = haloItemId;
        c.kind = kind;
        c.zoneUuid = clean(zoneId);
        c.serviceOfferingUuid = clean(serviceOfferingId);
        c.diskOfferingUuid = clean(diskOfferingId);
        c.templateUuid = clean(templateId);
        c.networkOfferingUuid = clean(networkOfferingId);
        c.vpcOfferingUuid = clean(vpcOfferingId);
        c.defaults = parseDefaults(defaults);
        c.enabled = enabled == null || enabled;
        List<String> warnings = wiring.gateway().validateCatalog(c);
        wiring.store().saveCatalog(c);
        event(EVENT_CATALOG_CREATE, "Mapped Halo item " + haloItemId + " to " + kind);
        return toResponse(c, warnings);
    }

    @Override
    public HaloOrderCatalogResponse updateCatalogItem(String id, String kind, String zoneId, String serviceOfferingId, String diskOfferingId, String templateId, String networkOfferingId,
            String vpcOfferingId, String defaults, Boolean enabled) {
        CatalogItem c = wiring.store().catalogByUuid(id);
        if (c == null) {
            throw new InvalidParameterValueException("Unknown catalogue row " + id);
        }
        if (kind != null) {
            validKind(kind);
            c.kind = kind;
        }
        if (zoneId != null) {
            c.zoneUuid = clean(zoneId);
        }
        if (serviceOfferingId != null) {
            c.serviceOfferingUuid = clean(serviceOfferingId);
        }
        if (diskOfferingId != null) {
            c.diskOfferingUuid = clean(diskOfferingId);
        }
        if (templateId != null) {
            c.templateUuid = clean(templateId);
        }
        if (networkOfferingId != null) {
            c.networkOfferingUuid = clean(networkOfferingId);
        }
        if (vpcOfferingId != null) {
            c.vpcOfferingUuid = clean(vpcOfferingId);
        }
        if (defaults != null) {
            c.defaults = parseDefaults(defaults);
        }
        if (enabled != null) {
            c.enabled = enabled;
        }
        List<String> warnings = wiring.gateway().validateCatalog(c);
        wiring.store().saveCatalog(c);
        event(EVENT_CATALOG_UPDATE, "Updated the catalogue row of Halo item " + c.haloItemId);
        return toResponse(c, warnings);
    }

    @Override
    public void deleteCatalogItem(String id) {
        CatalogItem c = wiring.store().catalogByUuid(id);
        if (c == null) {
            throw new InvalidParameterValueException("Unknown catalogue row " + id);
        }
        if (wiring.store().catalogInUse(c.id)) {
            throw new InvalidParameterValueException("An order line used this row: disable it instead (enabled=false)");
        }
        wiring.store().deleteCatalog(c.id);
        event(EVENT_CATALOG_DELETE, "Deleted the catalogue row of Halo item " + c.haloItemId);
    }

    // ------------------------------------------------------------------ orders

    private HaloOrderResponse toResponse(OrderRow o, boolean full, String message) {
        HaloOrderResponse r = new HaloOrderResponse();
        r.setId(o.uuid);
        r.setHaloSalesOrderId(o.soId);
        r.setHaloQuoteId(o.quoteId);
        r.setHaloClientId(o.clientId);
        r.setState(o.state.name());
        r.setStatusNote(o.statusNote);
        r.setPlanRevision(o.planRevision);
        r.setApproved(o.approved);
        r.setApprovedBy(o.approvedBy);
        r.setApprovedAt(date(o.approvedAt));
        r.setHaloTicketId(o.haloTicketId);
        r.setFailureReason(o.failureReason);
        r.setExecutionMode(mode().name().toLowerCase());
        r.setMessage(message);
        r.setCreated(date(o.created));
        r.setUpdated(date(o.updated));
        if (full) {
            r.setPlan(o.planJson);
            r.setNeedsInput(o.needsInputJson);
            r.setOverrides(o.overridesJson);
            List<Map<String, Object>> lines = new ArrayList<>();
            for (OrderLineRow l : wiring.store().lines(o.id)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("lineId", l.haloLineId);
                m.put("itemId", l.haloItemId);
                m.put("item", l.itemName);
                m.put("quantity", l.quantity);
                m.put("state", l.state);
                m.put("params", l.paramsJson);
                lines.add(m);
            }
            r.setLines(json(lines));
            List<Map<String, Object>> jobs = new ArrayList<>();
            for (DeployJob j : wiring.store().jobs(o.id)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", j.uuid);
                m.put("seq", j.seq);
                m.put("step", j.step);
                m.put("key", j.naturalKey);
                m.put("state", j.state);
                m.put("attempts", j.attempts);
                m.put("asyncJobId", j.asyncJobId);
                m.put("result", j.resultType == null ? null : j.resultType + ":" + j.resultUuid);
                m.put("error", j.error);
                m.put("started", j.started == null ? null : j.started.toString());
                m.put("finished", j.finished == null ? null : j.finished.toString());
                jobs.add(m);
            }
            r.setJobs(json(jobs));
        }
        return r;
    }

    @Override
    public List<HaloOrderResponse> listOrders(String id, String state, Long haloSalesOrderId, Long haloClientId) {
        boolean root = isRootAdmin();
        Set<Long> allowed = root ? null : mappings.clientsForDomain(caller().getDomainId(), Instant.now());
        List<HaloOrderResponse> out = new ArrayList<>();
        for (OrderRow o : wiring.store().all()) {
            if (id != null && !id.equals(o.uuid) || state != null && !state.equalsIgnoreCase(o.state.name()) || haloSalesOrderId != null && haloSalesOrderId != o.soId
                    || haloClientId != null && haloClientId != o.clientId || !root && !allowed.contains(o.clientId)) {
                continue;
            }
            out.add(toResponse(o, root, null));
        }
        return out;
    }

    @Override
    public HaloOrderResponse updatePlan(String id, int expectedRevision, String overrides) {
        return guard(() -> toResponse(wiring.engine().updatePlan(id, expectedRevision, overrides, callerUserId()), true, null));
    }

    @Override
    public HaloOrderResponse approve(String id, Integer expectedRevision, boolean validateOnly) {
        return guard(() -> {
            ApproveOutcome out = wiring.engine().approve(id, expectedRevision == null ? -1 : expectedRevision, callerUserId(), validateOnly);
            return toResponse(wiring.store().findByUuid(id), true, out.message);
        });
    }

    @Override
    public HaloOrderResponse retryStep(String id, String stepId) {
        return guard(() -> {
            wiring.engine().retryStep(id, StringUtils.trimToNull(stepId), callerUserId());
            return toResponse(wiring.store().findByUuid(id), true, "Retrying");
        });
    }

    @Override
    public HaloOrderResponse rollback(String id) {
        return guard(() -> {
            wiring.engine().rollback(id, callerUserId());
            return toResponse(wiring.store().findByUuid(id), true, "Rollback started");
        });
    }

    @Override
    public HaloOrderResponse cancel(String id) {
        return guard(() -> {
            wiring.engine().cancel(id, callerUserId());
            return toResponse(wiring.store().findByUuid(id), true, "Cancelled");
        });
    }
}
