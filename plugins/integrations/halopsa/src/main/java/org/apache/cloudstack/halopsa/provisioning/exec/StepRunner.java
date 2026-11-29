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
package org.apache.cloudstack.halopsa.provisioning.exec;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.AccountInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.DomainInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.JobStatus;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.NetSpec;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.NetworkInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.Owner;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.Submitted;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.VmInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.VmSpec;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Runs one deploy step (DESIGN 9.3). Every step looks for an existing result first (a domain by name, a network by name in the account, a VM carrying
 * {@code halo.order.key}), persists the job as {@code running} before it submits anything, stores the async job id before it waits, and is never
 * re-submitted while its job is pending. The runner returns after one unit of work; the executor calls it again on the next tick.
 */
public class StepRunner {
    private static final Logger LOG = LogManager.getLogger(StepRunner.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** CloudStack ResourceLimit.ResourceType ordinals. */
    private static final int LIMIT_USER_VM = 0;
    private static final int LIMIT_CPU = 8;
    private static final int LIMIT_MEMORY = 9;
    private static final int LIMIT_PRIMARY_STORAGE = 10;
    static final String RETRY_FLAG = "_retry";
    static final String ROLLBACK_FLAG = "_rollback";

    public enum Outcome { DONE, WAIT, FAILED }

    private final EngineDeps d;

    public StepRunner(EngineDeps d) {
        this.d = d;
    }

    // ------------------------------------------------------------------ helpers

    static Map<String, Object> params(DeployJob j) {
        if (j.paramsJson == null || j.paramsJson.isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            return MAPPER.readValue(j.paramsJson, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Unreadable step parameters of " + j.naturalKey + ": " + e.getMessage(), e);
        }
    }

    static void putParams(DeployJob j, Map<String, Object> p) {
        try {
            j.paramsJson = MAPPER.writeValueAsString(p);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String str(Map<String, Object> p, String k) {
        Object o = p.get(k);
        return o == null ? null : o.toString();
    }

    private static Long lng(Map<String, Object> p, String k) {
        Object o = p.get(k);
        return o == null ? null : Long.valueOf(((Number) o).longValue());
    }

    private static Integer intg(Map<String, Object> p, String k) {
        Object o = p.get(k);
        return o == null ? null : Integer.valueOf(((Number) o).intValue());
    }

    private static DeployJob byKey(List<DeployJob> jobs, String key) {
        for (DeployJob x : jobs) {
            if (x.naturalKey.equals(key)) {
                return x;
            }
        }
        return null;
    }

    private static DeployJob byStep(List<DeployJob> jobs, String step) {
        for (DeployJob x : jobs) {
            if (x.step.equals(step)) {
                return x;
            }
        }
        return null;
    }

    private Instant now() {
        return d.clock.instant();
    }

    private Outcome done(DeployJob j, String type, String uuid) {
        j.state = DeployJob.SUCCEEDED;
        j.resultType = type;
        if (uuid != null) {
            j.resultUuid = uuid;
        }
        j.error = null;
        j.finished = now();
        d.store.saveJob(j);
        return Outcome.DONE;
    }

    private Outcome fail(DeployJob j, String error) {
        j.state = DeployJob.FAILED;
        j.error = error;
        j.finished = now();
        d.store.saveJob(j);
        return Outcome.FAILED;
    }

    private Outcome skip(DeployJob j, String why) {
        j.state = DeployJob.SKIPPED;
        j.error = why;
        j.finished = now();
        d.store.saveJob(j);
        return Outcome.DONE;
    }

    /** Domain, account and ids of the order's owner; the ids are null until the plan's own create steps have run. */
    public Owner ownerOf(OrderPlan plan, List<DeployJob> jobs) {
        Owner o = new Owner();
        String domainUuid = plan.client.domainUuid;
        String accountUuid = plan.client.accountUuid;
        DeployJob dj = byStep(jobs, DeployJob.CREATE_DOMAIN);
        if (domainUuid == null && dj != null && dj.resultUuid != null) {
            domainUuid = dj.resultUuid;
        }
        DeployJob aj = byStep(jobs, DeployJob.CREATE_ACCOUNT);
        if (accountUuid == null && aj != null && aj.resultUuid != null) {
            accountUuid = aj.resultUuid;
        }
        if (domainUuid != null) {
            Optional<DomainInfo> dom = d.gw.domainByUuid(domainUuid);
            if (dom.isPresent()) {
                o.domainId = dom.get().id;
                o.domainUuid = dom.get().uuid;
            }
        }
        if (accountUuid != null) {
            Optional<AccountInfo> acc = d.gw.accountByUuid(accountUuid);
            if (acc.isPresent()) {
                o.accountId = acc.get().id;
                o.accountUuid = acc.get().uuid;
                o.accountName = acc.get().name;
            }
        }
        return o;
    }

    // ------------------------------------------------------------------ dispatch

    /** Runs the next unit of work of the job. The job row is marked running (and persisted) before anything is submitted. */
    public Outcome run(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j, Long userId) {
        if (DeployJob.PENDING.equals(j.state)) {
            j.state = DeployJob.RUNNING;
            j.attempts++;
            j.started = now();
            j.error = null;
            j.finished = null;
            d.store.saveJob(j);
        }
        try {
            switch (j.step) {
                case DeployJob.CREATE_DOMAIN:
                    return createDomain(o, j, userId);
                case DeployJob.CREATE_ACCOUNT:
                    return createAccount(o, plan, jobs, j, userId);
                case DeployJob.CREATE_MAPPING:
                    return createMapping(o, plan, jobs, j, userId);
                case DeployJob.SET_LIMITS:
                    return setLimits(o, plan, jobs, j, userId);
                case DeployJob.CREATE_NETWORK:
                    return createNetwork(o, plan, jobs, j, userId);
                case DeployJob.DEPLOY_VM:
                    return deployVm(o, plan, jobs, j, userId);
                case DeployJob.ENSURE_ASSET:
                    return ensureAsset(o, plan, jobs, j);
                case DeployJob.TICKET_NOTE:
                    return ticketNote(o, jobs, j);
                case DeployJob.SO_STATUS:
                    return soStatus(o, j, userId);
                default:
                    return fail(j, "unknown step " + j.step);
            }
        } catch (RuntimeException e) {
            LOG.warn("Order {} step {} failed: {}", o.uuid, j.naturalKey, e.toString());
            return fail(j, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    // ------------------------------------------------------------------ steps

    private Outcome createDomain(OrderRow o, DeployJob j, Long userId) {
        Map<String, Object> p = params(j);
        String name = str(p, "name");
        Long parent = lng(p, "parentDomainId");
        Optional<DomainInfo> ex = d.gw.findDomain(name, parent);
        if (ex.isPresent()) {
            d.hist(o, "Step", "Domain " + name + " already exists: reused", userId);
            return done(j, "domain", ex.get().uuid);
        }
        DomainInfo created = d.gw.createDomain(name, parent);
        d.event(EventSink.STEP, "Order " + o.uuid + " created domain " + name + " (" + created.uuid + ")", userId);
        d.hist(o, "Step", "Created domain " + name, userId);
        return done(j, "domain", created.uuid);
    }

    private Outcome createAccount(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j, Long userId) {
        Owner owner = ownerOf(plan, jobs);
        if (owner.domainId == null) {
            return fail(j, "the domain is not there (create_domain has not succeeded)");
        }
        String name = str(params(j), "name");
        Optional<AccountInfo> ex = d.gw.findAccount(name, owner.domainId);
        if (ex.isPresent()) {
            d.hist(o, "Step", "Account " + name + " already exists: reused", userId);
            return done(j, "account", ex.get().uuid);
        }
        AccountInfo a = d.gw.createAccount(name, owner.domainId);
        d.event(EventSink.STEP, "Order " + o.uuid + " created account " + name + " (" + a.uuid + ")", userId);
        d.hist(o, "Step", "Created account " + name, userId);
        return done(j, "account", a.uuid);
    }

    private Outcome createMapping(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j, Long userId) {
        Owner owner = ownerOf(plan, jobs);
        if (owner.domainId == null) {
            return fail(j, "the domain is not there (create_domain has not succeeded)");
        }
        if (d.mapAdmin.isMapped(owner.domainId, o.clientId)) {
            return done(j, "mapping", owner.domainUuid);
        }
        d.mapAdmin.mapDomain(owner.domainUuid, o.clientId);
        d.event(EventSink.STEP, "Order " + o.uuid + " mapped domain " + owner.domainUuid + " to Halo client " + o.clientId, userId);
        d.hist(o, "Step", "Mapped domain " + owner.domainUuid + " to Halo client " + o.clientId, userId);
        return done(j, "mapping", owner.domainUuid);
    }

    private Outcome setLimits(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j, Long userId) {
        Owner owner = ownerOf(plan, jobs);
        if (owner.accountId == null) {
            return fail(j, "the account is not there (create_account has not succeeded)");
        }
        Optional<AccountInfo> acc = d.gw.accountByUuid(owner.accountUuid);
        if (!acc.isPresent()) {
            return fail(j, "the account " + owner.accountUuid + " vanished");
        }
        Map<String, Object> p = params(j);
        // limits are absolute values, so repeating the step is harmless
        setLimit(acc.get(), LIMIT_USER_VM, lng(p, "instances"));
        setLimit(acc.get(), LIMIT_CPU, lng(p, "cpu"));
        setLimit(acc.get(), LIMIT_MEMORY, lng(p, "memoryMb"));
        setLimit(acc.get(), LIMIT_PRIMARY_STORAGE, lng(p, "primaryStorageGb"));
        d.event(EventSink.STEP, "Order " + o.uuid + " set resource limits on account " + acc.get().name + " (" + p + ")", userId);
        d.hist(o, "Step", "Set resource limits on account " + acc.get().name + ": " + p, userId);
        return done(j, "limits", acc.get().uuid);
    }

    private void setLimit(AccountInfo a, int type, Long max) {
        if (max != null && max > 0) {
            d.gw.setLimit(a, type, max);
        }
    }

    private Outcome createNetwork(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j, Long userId) {
        Owner owner = ownerOf(plan, jobs);
        if (owner.accountId == null) {
            return fail(j, "the account is not there");
        }
        Map<String, Object> p = params(j);
        String name = str(p, "name");
        if (j.asyncJobId == null) {
            Optional<NetworkInfo> ex = d.gw.findNetwork(name, owner.accountId);
            if (ex.isPresent()) {
                d.hist(o, "Step", "Network " + name + " already exists: reused", userId);
                return done(j, "network", ex.get().uuid);
            }
            NetSpec s = new NetSpec();
            s.orderKey = j.naturalKey;
            s.name = name;
            s.zoneUuid = str(p, "zoneUuid");
            s.networkOfferingUuid = str(p, "networkOfferingUuid");
            s.gateway = str(p, "gateway");
            s.netmask = str(p, "netmask");
            Submitted sub = d.gw.submitNetwork(s, owner);
            if (sub.jobId == null) {
                // a synchronous create: it has finished
                d.event(EventSink.STEP, "Order " + o.uuid + " created network " + name + " (" + sub.resultUuid + ")", userId);
                d.hist(o, "Step", "Created network " + name + " (" + sub.resultUuid + ")", userId);
                return done(j, "network", sub.resultUuid);
            }
            j.asyncJobId = sub.jobId;
            j.resultUuid = sub.resultUuid;
            d.store.saveJob(j);
            d.event(EventSink.STEP, "Order " + o.uuid + " submitted network " + name + " (job " + sub.jobId + ")", userId);
            d.hist(o, "Step", "Submitted network " + name + " (job " + sub.jobId + ")", userId);
        }
        return poll(o, j, "network", userId, p);
    }

    private Outcome deployVm(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j, Long userId) {
        Owner owner = ownerOf(plan, jobs);
        if (owner.accountId == null) {
            return fail(j, "the account is not there");
        }
        Map<String, Object> p = params(j);
        if (j.asyncJobId == null) {
            Optional<VmInfo> found = d.gw.findVmByOrderKey(j.naturalKey);
            VmInfo existing = null;
            if (found.isPresent() && !found.get().isGone()) {
                existing = found.get();
                // only a Running VM counts as deployed: a Stopped one with this key is a start that a restart cancelled, and submitDeployVm refuses it
                if ("Running".equals(existing.state)) {
                    d.hist(o, "Step", "VM " + str(p, "name") + " already exists (" + existing.state + "): reused", userId);
                    return done(j, "vm", existing.uuid);
                }
                if ("Starting".equals(existing.state)) {
                    return waitOrTimeout(j, "a deploy of " + str(p, "name") + " is already starting; waiting for it");
                }
            }
            VmSpec s = new VmSpec();
            s.orderKey = j.naturalKey;
            s.name = str(p, "name");
            s.zoneUuid = str(p, "zoneUuid");
            s.serviceOfferingUuid = str(p, "serviceOfferingUuid");
            s.templateUuid = str(p, "templateUuid");
            s.diskOfferingUuid = str(p, "diskOfferingUuid");
            s.diskGb = lng(p, "diskGb");
            s.networkUuid = str(p, "networkUuid");
            s.networkName = str(p, "networkName");
            s.ip = str(p, "ip");
            s.cpu = intg(p, "cpu");
            s.ramMb = intg(p, "ramMb");
            String from = str(p, "networkFromKey");
            if (from != null) {
                DeployJob nj = byKey(jobs, from);
                if (nj == null || !DeployJob.SUCCEEDED.equals(nj.state) || nj.resultUuid == null) {
                    return fail(j, "the network step " + from + " has not succeeded");
                }
                s.networkUuid = nj.resultUuid;
            }
            Submitted sub = d.gw.submitDeployVm(s, owner, existing);
            j.asyncJobId = sub.jobId;
            j.resultUuid = sub.resultUuid;
            d.store.saveJob(j);
            d.event(EventSink.STEP, "Order " + o.uuid + " submitted deploy of VM " + s.name + " (job " + sub.jobId + ")", userId);
            d.hist(o, "Step", "Submitted deploy of VM " + s.name + " (job " + sub.jobId + ")", userId);
        }
        return poll(o, j, "vm", userId, p);
    }

    private Outcome waitOrTimeout(DeployJob j, String why) {
        if (timedOut(j)) {
            return fail(j, why + "; gave up after " + d.settings.jobTimeoutSeconds() + " s. Use retry to look again");
        }
        return Outcome.WAIT;
    }

    private boolean timedOut(DeployJob j) {
        return j.started != null && Duration.between(j.started, now()).getSeconds() > d.settings.jobTimeoutSeconds();
    }

    /** Reads the async job once. After a retry, a failed old job is replaced by a fresh submit on the next run. */
    private Outcome poll(OrderRow o, DeployJob j, String type, Long userId, Map<String, Object> p) {
        JobStatus st = d.gw.jobStatus(j.asyncJobId);
        switch (st.state) {
            case SUCCEEDED: {
                String uuid = st.resultUuid != null ? st.resultUuid : j.resultUuid;
                if ("vm".equals(type)) {
                    Optional<VmInfo> vm = uuid == null ? d.gw.findVmByOrderKey(j.naturalKey) : d.gw.vmByUuid(uuid);
                    if (!vm.isPresent() || vm.get().isGone()) {
                        return fail(j, "the Austin Cloud job " + j.asyncJobId + " succeeded but the VM is not there");
                    }
                    uuid = vm.get().uuid;
                    d.hist(o, "Step", "VM " + vm.get().name + " deployed (" + vm.get().state + ", " + uuid + ")", userId);
                    d.note(o, "Deployed VM " + vm.get().name + " (" + uuid + ")");
                } else {
                    d.hist(o, "Step", "Network " + str(p, "name") + " created (" + uuid + ")", userId);
                }
                p.remove(RETRY_FLAG);
                putParams(j, p);
                return done(j, type, uuid);
            }
            case FAILED: {
                if (p.containsKey(RETRY_FLAG)) {
                    // the old job really failed: forget it and submit afresh on the next run
                    p.remove(RETRY_FLAG);
                    putParams(j, p);
                    j.asyncJobId = null;
                    j.resultUuid = null;
                    j.started = now();
                    d.store.saveJob(j);
                    return Outcome.WAIT;
                }
                return fail(j, "Austin Cloud job " + j.asyncJobId + " failed: " + st.error);
            }
            default:
                return waitOrTimeout(j, "Austin Cloud job " + j.asyncJobId + " is still pending");
        }
    }

    private Outcome ensureAsset(OrderRow o, OrderPlan plan, List<DeployJob> jobs, DeployJob j) {
        AssetLinks a = d.assets.get();
        if (a == null || a.isDefault()) {
            return skip(j, "the assets lane is not installed");
        }
        DeployJob vmJob = byKey(jobs, str(params(j), "vmKey"));
        if (vmJob == null || vmJob.resultUuid == null) {
            return fail(j, "the VM of this asset step was not deployed");
        }
        Owner owner = ownerOf(plan, jobs);
        HaloWriteResult r = a.ensureAsset(new ResourceRef("VirtualMachine", vmJob.resultUuid, owner.domainId == null ? 0 : owner.domainId, owner.accountId == null ? 0 : owner.accountId));
        if (r.getState() == OutboxState.rejected && r.getOutboxId() == 0) {
            return skip(j, "the assets feature is off: " + r.getMessage());
        }
        if (!r.isSuccess()) {
            return fail(j, "asset write-back " + r.getState() + ": " + r.getMessage());
        }
        d.hist(o, "Writeback", "Asset for VM " + vmJob.resultUuid + ": " + r.getState() + (r.getHaloObjectId() == null ? "" : " (Halo asset " + r.getHaloObjectId() + ")"), null);
        j.resultType = "asset";
        j.resultUuid = r.getHaloObjectId() == null ? null : String.valueOf(r.getHaloObjectId());
        return done(j, "asset", j.resultUuid);
    }

    private Outcome ticketNote(OrderRow o, List<DeployJob> jobs, DeployJob j) {
        List<String> vms = new ArrayList<>();
        for (DeployJob x : jobs) {
            if (DeployJob.DEPLOY_VM.equals(x.step) && DeployJob.SUCCEEDED.equals(x.state)) {
                Map<String, Object> p = params(x);
                vms.add(str(p, "name") + " (" + x.resultUuid + ")");
            }
        }
        d.note(o, "The order is complete in Austin Cloud. Deployed: " + (vms.isEmpty() ? "nothing" : String.join(", ", vms)));
        if (o.ticketLinkId != null && o.ticketLinkId > 0) {
            TicketLinks t = d.tickets.get();
            t.resolve(new TicketRef(o.ticketLinkId, o.haloTicketId), "Order complete");
        }
        return done(j, "ticket", o.haloTicketId == null ? null : String.valueOf(o.haloTicketId));
    }

    private Outcome soStatus(OrderRow o, DeployJob j, Long userId) {
        boolean ready = j.naturalKey.endsWith(":ready");
        long target = ready ? d.settings.soStatusReady() : d.settings.soStatusInProgress();
        long soId = o.soId;
        String payload = "[{\"id\":" + soId + ",\"status\":" + target + "}]";
        Reconciler rec = new Reconciler() {
            @Override
            public Before before(org.apache.cloudstack.halopsa.spi.HaloClient client) {
                JsonNode n = client.getById("SalesOrder", soId, null, CallClass.WRITE);
                if (n == null) {
                    return new Before(Before.Action.UPDATE, "sales order " + soId + " was not found; would still set status " + target, soId);
                }
                int cur = n.path("status").asInt(-1);
                return cur == target ? new Before(Before.Action.NO_CHANGE, "status is already " + target, soId)
                        : new Before(Before.Action.UPDATE, "would set status " + cur + " to " + target, soId);
            }

            @Override
            public After after(org.apache.cloudstack.halopsa.spi.HaloClient client, JsonNode response) {
                JsonNode n = client.getById("SalesOrder", soId, null, CallClass.WRITE);
                int cur = n == null ? -1 : n.path("status").asInt(-1);
                return new After(cur == target, cur == target ? "verified" : "status reads " + cur + ", expected " + target, soId);
            }
        };
        HaloWriteResult r;
        try {
            r = d.writer.submit(new HaloWriteIntent(Feature.PROVISIONING, "so_status", "so:" + soId + ":" + target, "POST", "/SalesOrder", payload, rec, "SalesOrder", soId).byUser(userId));
        } catch (HaloApiException e) {
            r = null;
            LOG.warn("Sales order status write failed: {}", e.getMessage());
        }
        if (r == null || !r.isSuccess()) {
            String msg = "Halo order status write: " + (r == null ? "failed" : r.getState() + " " + r.getMessage());
            if (!ready) {
                // a status that cannot be set must not hold up the deployment
                return skip(j, msg);
            }
            return fail(j, msg);
        }
        d.hist(o, "Writeback", "Halo sales order status " + target + ": " + r.getState(), userId);
        return done(j, "so_status", String.valueOf(target));
    }
}
