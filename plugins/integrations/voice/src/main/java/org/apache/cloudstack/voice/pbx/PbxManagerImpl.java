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
package org.apache.cloudstack.voice.pbx;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.pbx.api.command.ConfigureVoicePbxCmd;
import org.apache.cloudstack.voice.pbx.api.command.CreateVoiceAtaConfigCmd;
import org.apache.cloudstack.voice.pbx.api.command.ListVoicePbxExtensionsCmd;
import org.apache.cloudstack.voice.pbx.api.command.ListVoicePbxsCmd;
import org.apache.cloudstack.voice.pbx.api.command.SetupVoicePbxCmd;
import org.apache.cloudstack.voice.pbx.api.response.VoiceAtaConfigResponse;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxExtensionResponse;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxInfoResponse;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.Account;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The PBX lane (DESIGN 5.2, 7.1, 7.2, 7.4): the PBX list, setup and configure of Yeastar PSEs, the Yeastar read poll, the setup-wizard watchdog and
 * the ATA configuration sheet. Registering, updating and the admin-password reveal belong to core. Every command here except the two list reads is
 * Root Admin only and fails closed in code as well.
 */
public class PbxManagerImpl extends ManagerBase implements PbxService, Configurable {
    private static final Logger LOG = LogManager.getLogger(PbxManagerImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Integer> WatchdogMinutes = new ConfigKey<>(CATEGORY, Integer.class, "voice.pbx.watchdog.minutes", "60",
            "Minutes a Yeastar PSE may stay in its setup wizard before the watchdog stops its VM through CloudStack. 0 disables the watchdog.", true);
    public static final ConfigKey<String> WatchdogSince = new ConfigKey<>(CATEGORY, String.class, "voice.pbx.watchdog.since", "",
            "ISO instant (for example 2026-12-01T00:00:00Z). Only PSE VMs created after it that have no PBX row are watched; empty watches none. Set at go-live, so the existing PBX VMs are never candidates.", true);

    @Inject
    private HistoryService history;
    @Inject
    private JobService jobs;
    @Inject
    private WriteGuard guard;
    @Inject
    private AssignmentService assignments;
    @Inject
    private LimitService limits;
    @Inject
    private VoiceAlerts alerts;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private VoiceAccess access;
    @Inject
    private VoiceServices services;
    @Inject
    private ProviderStore providers;
    @Inject
    private VmGateway vmGateway;
    @Inject
    private PseGateway pseGateway;
    @Inject
    private DomainDao domainDao;

    private final PbxRepo repo = new JdbcPbxRepo();
    private final Set<String> activeJobs = ConcurrentHashMap.newKeySet();
    private ExecutorService executor;
    private PbxSetupFlow flow;
    private PbxPoller poller;
    private SetupWatchdog watchdog;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        return true;
    }

    @Override
    public boolean start() {
        executor = Executors.newCachedThreadPool(new NamedThreadFactory("VoicePbxSetup"));
        scheduler.register("pbx", () -> poller().targets(), () -> Duration.ofSeconds(Math.max(0, VoiceConfig.YeastarPollInterval.value())), ctx -> poller().run(ctx));
        scheduler.register("pbx-watchdog", () -> Collections.singletonList(0L), () -> Duration.ofMinutes(5), ctx -> watchdog().tick());
        return true;
    }

    @Override
    public boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    // ---------------------------------------------------------------- wiring

    private synchronized PbxSetupFlow flow() {
        if (flow == null) {
            flow = new PbxSetupFlow(repo, pseGateway, vmGateway, jobs, guard, history, services.trunks(), services.numbers(), () -> {
                List<Long> ids = providers.enabledIds();
                return ids.isEmpty() ? null : ids.get(0);
            }, System::currentTimeMillis, Thread::sleep, new PbxSetupFlow.Timing());
        }
        return flow;
    }

    private synchronized PbxPoller poller() {
        if (poller == null) {
            poller = new PbxPoller(repo, pseGateway, history, alerts, Instant::now);
        }
        return poller;
    }

    private synchronized SetupWatchdog watchdog() {
        if (watchdog == null) {
            watchdog = new SetupWatchdog(repo, vmGateway, guard, history, alerts, (type, description, ok) -> {
                try {
                    ActionEventUtils.onCompletedActionEvent(User.UID_SYSTEM, Account.ACCOUNT_ID_SYSTEM, ok ? EventVO.LEVEL_INFO : EventVO.LEVEL_ERROR, type, description, null, null, 0);
                } catch (RuntimeException e) {
                    LOG.debug("Could not record event {}: {}", type, e.getMessage());
                }
            }, () -> WatchdogMinutes.value(), PbxManagerImpl::watchdogSince, Instant::now);
        }
        return watchdog;
    }

    static Instant watchdogSince() {
        String v = StringUtils.trimToNull(WatchdogSince.value());
        try {
            return v == null ? null : Instant.parse(v);
        } catch (java.time.format.DateTimeParseException e) {
            LOG.warn("voice.pbx.watchdog.since is not an ISO instant: {}", v);
            return null;
        }
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private void requireRootAdmin() {
        if (!access.isRootAdmin()) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this");
        }
    }

    private Long userId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description, boolean ok) {
        try {
            ActionEventUtils.onCompletedActionEvent(userId(), CallContext.current().getCallingAccount().getId(), ok ? EventVO.LEVEL_INFO : EventVO.LEVEL_ERROR, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private DomainVO requireDomain(String id) {
        DomainVO d = StringUtils.isBlank(id) ? null : domainDao.findByUuid(id);
        if (d == null) {
            throw refuse("Domain not found: " + id);
        }
        return d;
    }

    private String domainName(Long id) {
        DomainVO d = id == null ? null : domainDao.findByIdIncludingRemoved(id);
        return d == null ? null : d.getName();
    }

    private String domainUuid(Long id) {
        DomainVO d = id == null ? null : domainDao.findByIdIncludingRemoved(id);
        return d == null ? null : d.getUuid();
    }

    private Long pbxDomain(PbxRow r) {
        OwnerRef o = assignments.owner(SubjectType.PBX, null, r.uuid, Instant.now());
        return o == null ? null : o.domainId;
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    // ---------------------------------------------------------------- reads

    private VoicePbxInfoResponse toResponse(PbxRow r, boolean admin) {
        VoicePbxInfoResponse p = new VoicePbxInfoResponse();
        p.setId(r.uuid);
        p.setKind(r.kind);
        p.setName(r.name);
        p.setVersion(r.version);
        p.setHealth(r.health);
        p.setSetupState(r.setupState);
        p.setHasAdminPassword(r.hasAdminPassword);
        p.setAdminUsername(r.adminUsername);
        p.setHasApiCredentials(r.hasApiCredentials);
        p.setMigrating("3cx".equals(r.kind));
        p.setLastSync(date(r.lastSync));
        Long dom = pbxDomain(r);
        p.setDomainId(domainUuid(dom));
        p.setDomain(domainName(dom));
        int[] ext = repo.extensionCount(r.id);
        p.setExtensions(ext[0]);
        p.setExtensionsOnline(ext[1]);
        p.setPhones(repo.phoneCounts(r.id)[0]);
        if (r.capacityJson != null) {
            try {
                p.setExtensionCapacity(MAPPER.readTree(r.capacityJson).path("extensions").asInt());
            } catch (java.io.IOException e) {
                LOG.debug("Unreadable capacity of PBX {}", r.name);
            }
        }
        if (r.trunkId != null) {
            TrunkRef t = repo.trunkRef(r.trunkId);
            if (t != null) {
                p.setTrunkSipUser(t.sipUser);
                p.setTrunkAlias(t.alias);
            }
        }
        if (admin) {
            p.setVmId(r.vmUuid);
            p.setBaseUrl(r.baseUrl);
            if (r.vmUuid != null) {
                VmGateway.Vm vm = vmGateway.find(r.vmUuid);
                p.setVmState(vm == null ? "Gone" : vm.state);
            }
            p.setWatchdogMinutes(SetupWatchdog.minutesLeft(r, WatchdogMinutes.value(), Instant.now()));
        }
        return p;
    }

    @Override
    public List<VoicePbxInfoResponse> listPbxs(String id, String domainId) {
        boolean admin = access.isRootAdmin();
        Long wanted = StringUtils.isBlank(domainId) ? null : requireDomain(domainId).getId();
        List<VoicePbxInfoResponse> out = new ArrayList<>();
        for (PbxRow r : repo.all()) {
            if (StringUtils.isNotBlank(id) && !id.equals(r.uuid)) {
                continue;
            }
            Long dom = pbxDomain(r);
            if (!access.mayRead(dom) || wanted != null && !wanted.equals(dom)) {
                continue;
            }
            out.add(toResponse(r, admin));
        }
        return out;
    }

    @Override
    public List<VoicePbxExtensionResponse> listExtensions(String pbxId) {
        PbxRow r = repo.find(pbxId);
        if (r == null) {
            throw refuse("PBX not found");
        }
        access.requireRead(pbxDomain(r));
        List<VoicePbxExtensionResponse> out = new ArrayList<>();
        for (PbxRepo.ExtRow e : repo.extensions(r.id)) {
            VoicePbxExtensionResponse x = new VoicePbxExtensionResponse();
            x.setNumber(e.number);
            x.setName(e.name);
            x.setOnline(e.online);
            x.setLastSeen(date(e.lastSeen));
            out.add(x);
        }
        return out;
    }

    // ---------------------------------------------------------------- setup

    private PbxSpec spec(String config, PbxSpec stored) {
        PbxSpec given;
        try {
            given = PbxSpec.parse(config);
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        PbxSpec merged = stored == null ? given : stored.merge(given);
        try {
            return merged.validated();
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
    }

    private PbxSpec storedSpec(String uuid) {
        String json = repo.loadSpec(uuid);
        return json == null ? null : PbxSpec.parse(json);
    }

    @Override
    public VoicePbxInfoResponse setup(String vmId, String id, String name, String domainId, String activationCode, String adminEmail, String config, String ipAddress) {
        requireRootAdmin();
        final PbxRow row;
        final long domain;
        PbxSpec stored = null;
        if (StringUtils.isNotBlank(id)) {
            row = repo.find(id);
            if (row == null || !"yeastar_pse".equals(row.kind)) {
                throw refuse("Yeastar PSE not found");
            }
            Long d = pbxDomain(row);
            if (d == null) {
                throw refuse("This PBX has no customer domain");
            }
            domain = d;
            stored = storedSpec(row.uuid);
        } else {
            if (StringUtils.isAnyBlank(vmId, name, domainId)) {
                throw refuse("vmid, name and domainid are required for a new PBX");
            }
            if (StringUtils.isBlank(activationCode) || StringUtils.isBlank(adminEmail)) {
                throw refuse("A new PSE needs its Yeastar activation code and the administrator e-mail address");
            }
            if (vmGateway.find(vmId) == null) {
                throw refuse("VM not found: " + vmId);
            }
            if (VoiceDb.queryOne("SELECT id FROM cloud.voice_pbx WHERE vm_uuid = ? AND removed IS NULL", vmId) != null) {
                throw refuse("This VM already has a PBX record: run setupVoicePbx with its id to resume it");
            }
            DomainVO d = requireDomain(domainId);
            domain = d.getId();
            final String uuid = UUID.randomUUID().toString();
            // the row exists before anything else so the watchdog covers the VM from its first boot (DESIGN 7.1)
            row = limits.checkedCreate(domain, LimitType.PBXS, 1, () -> repo.insertPending(uuid, name.trim(), vmId));
            assignments.assign(SubjectType.PBX, null, uuid, domain, false, Instant.now(), userId());
            history.record("pbx", uuid, "VOICE.PBX.SETUP", "Provisioning started for " + d.getName(), userId());
        }
        PbxSpec spec = spec(config, stored);
        if (StringUtils.isNotBlank(adminEmail)) {
            spec.adminEmail = adminEmail.trim();
        }
        if (spec.adminEmail == null && stored != null) {
            spec.adminEmail = stored.adminEmail;
        }
        if (!row.hasApiCredentials && StringUtils.isBlank(activationCode)) {
            throw refuse("The Yeastar activation code is required until the PSE is activated");
        }
        repo.saveSpec(row.uuid, spec.toJson());
        Mode mode = guard.mode(Area.PBX);
        ObjectNode req = MAPPER.createObjectNode();
        req.put("name", row.name);
        req.put("activationcode", StringUtils.isBlank(activationCode) ? "(already activated)" : "***");
        req.put("config", spec.toJson());
        final String job = jobs.start("pbx", row.uuid, "pbx-setup", mode, req.toString(), userId());
        activeJobs.add(job);
        final long uid = userId();
        final long aid = CallContext.current().getCallingAccount().getId();
        final String code = activationCode;
        final PbxSpec fspec = spec;
        executor.submit(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    CallContext.register(uid, aid);
                } catch (Exception e) {
                    LOG.warn("Could not register a call context for the PBX setup job: {}", e.getMessage());
                }
                try {
                    PbxSetupFlow.Outcome o = flow().setup(row.uuid, code, fspec, domain, job, uid, ipAddress);
                    event(EVENT_PBX_SETUP, "PBX " + row.name + (o.ok ? ": " : " failed: ") + o.message, o.ok);
                    if (o.ok) {
                        refreshPoll(row.id);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("PBX setup job {} failed: {}", job, e.getMessage());
                    jobs.finish(job, JobState.FAILED, null, e.getClass().getSimpleName() + ": " + e.getMessage());
                } finally {
                    activeJobs.remove(job);
                    CallContext.unregister();
                }
            }
        });
        VoicePbxInfoResponse r = toResponse(repo.find(row.uuid), true);
        r.setJobId(job);
        r.setMessage("Setup started; follow it in the PBX's Jobs tab");
        return r;
    }

    private void refreshPoll(long pbxId) {
        try {
            poller().pollOne(pbxId, null);
        } catch (RuntimeException e) {
            LOG.debug("Poll after PBX configure failed: {}", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- configure

    @Override
    public VoicePbxInfoResponse configure(String id, String config) {
        requireRootAdmin();
        PbxRow row = repo.find(id);
        if (row == null || !"yeastar_pse".equals(row.kind)) {
            throw refuse("Configure is for Yeastar PSEs; 3CX has trunk and number management only");
        }
        Long domain = pbxDomain(row);
        if (domain == null) {
            throw refuse("This PBX has no customer domain");
        }
        PbxSpec spec = spec(config, storedSpec(row.uuid));
        String job = jobs.start("pbx", row.uuid, "pbx-configure", guard.mode(Area.PBX), spec.toJson(), userId());
        activeJobs.add(job);
        PbxSetupFlow.Outcome o;
        try {
            o = flow().configure(row.uuid, spec, domain, job, userId());
        } finally {
            activeJobs.remove(job);
        }
        history.record("pbx", row.uuid, EVENT_PBX_CONFIGURE, o.message, userId());
        if (!o.ok) {
            throw refuse(o.message);
        }
        refreshPoll(row.id);
        VoicePbxInfoResponse r = toResponse(repo.find(row.uuid), true);
        r.setJobId(job);
        r.setMessage(o.message);
        return r;
    }

    // ---------------------------------------------------------------- ATA

    @Override
    public VoiceAtaConfigResponse createAtaConfig(String domainId, String trunkId, String offeringId, String alias, String numbers, String ipAuth) {
        requireRootAdmin();
        DomainVO domain = requireDomain(domainId);
        List<String> dids = new ArrayList<>();
        try {
            for (String n : StringUtils.defaultString(numbers).split("[,;\\s]+")) {
                if (!n.isEmpty()) {
                    dids.add(PbxSpec.normaliseNumber(n));
                }
            }
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        for (String did : dids) {
            OwnerRef o = services.numbers().findOwner(did, Instant.now());
            if (o == null || o.domainId != domain.getId()) {
                throw refuse("Number " + did + " is not assigned to this customer");
            }
        }
        String label = StringUtils.defaultIfBlank(trunkId, alias);
        if (StringUtils.isBlank(label)) {
            throw refuse("Give an existing trunk or an alias for a new one");
        }
        boolean dry = guard.check(Area.PBX, Collections.singletonList("ata:" + label)) == WriteGuard.Verdict.RECORD_ONLY;
        TrunkRef ref;
        String password = null;
        VoiceAtaConfigResponse r = new VoiceAtaConfigResponse();
        if (StringUtils.isNotBlank(trunkId)) {
            ref = services.trunks().find(trunkId);
            if (ref == null || ref.domainId == null || ref.domainId != domain.getId()) {
                throw refuse("Trunk " + trunkId + " was not found for this customer");
            }
            if (!dry) {
                password = services.trunks().fetchPassword(ref);
                history.record("trunk", ref.uuid, "VOICE.TRUNK.SECRET.REVEAL", "Password read for an ATA configuration sheet", userId());
            }
        } else {
            Long offering = repo.offeringId(offeringId);
            if (offering == null) {
                throw refuse("Choose the rate card (offeringid) of the new trunk");
            }
            List<Long> pids = providers.enabledIds();
            if (pids.isEmpty()) {
                throw refuse("No Voice provider is enabled");
            }
            if (dry) {
                r.setInstructions("Dry run (voice.pbx.mode=dryrun): no trunk was created. Set it to live to create the trunk and get the sheet.");
                r.setNumbers(String.join(", ", dids));
                return r;
            }
            TrunkSpec ts = new TrunkSpec();
            ts.providerId = pids.get(0);
            ts.domainId = domain.getId();
            ts.offeringId = offering;
            ts.alias = alias;
            if (StringUtils.isNotBlank(ipAuth)) {
                ts.ipAuth = new ArrayList<>(Collections.singletonList(ipAuth.contains("/") ? ipAuth.trim() : ipAuth.trim() + "/32"));
            }
            ts.actorUserId = userId();
            TrunkCreated tc = services.trunks().create(ts);
            ref = tc.trunk;
            password = tc.password();
        }
        String job = jobs.start("trunk", ref.uuid, "ata-config", dry ? Mode.DRYRUN : Mode.LIVE, "ATA configuration for " + label, userId());
        if (!dry) {
            for (String did : dids) {
                services.numbers().route(did, Collections.singletonList(new Destination(Destination.Type.TRUNK, ref.sipUser)), userId());
            }
        }
        jobs.step(job, "sheet", dry ? "dryrun: no password read, nothing routed" : "configuration sheet produced; routed " + dids.size() + " number(s)");
        jobs.finish(job, JobState.COMPLETED, "ATA configuration for trunk " + ref.sipUser, null);
        history.record("trunk", ref.uuid, EVENT_ATA_CREATE, "ATA configuration sheet produced" + (dids.isEmpty() ? "" : "; " + dids.size() + " number(s) routed"), userId());
        r.setTrunkId(ref.uuid);
        r.setSipServer(PbxSetupFlow.CARRIER_HOST);
        r.setSipPort(PbxSetupFlow.CARRIER_PORT);
        r.setSipUser(ref.sipUser);
        r.setAuthUser(ref.sipUser);
        r.setPassword(password);
        r.setTransport("UDP");
        r.setCodecs("PCMA, PCMU (G.729 only if the account has it)");
        r.setNumbers(String.join(", ", dids));
        r.setJobId(job);
        r.setInstructions("On the device, register line 1 to " + PbxSetupFlow.CARRIER_HOST + ":" + PbxSetupFlow.CARRIER_PORT + " (UDP) with SIP User ID and Authenticate ID "
                + ref.sipUser + " and the password above, which is shown only here. Set the preferred codecs to PCMA then PCMU. "
                + (dids.isEmpty() ? "No numbers were routed to it." : "These numbers ring the device: " + String.join(", ", dids) + "."));
        return r;
    }

    // ---------------------------------------------------------------- jobs

    /** A setup job that is still Running although no thread of this server runs it was cut short by a restart. Never throws. */
    public void refreshJob(String jobUuid) {
        try {
            if (activeJobs.contains(jobUuid)) {
                return;
            }
            VoiceDb.Row j = VoiceDb.queryOne("SELECT state FROM cloud.voice_job WHERE uuid = ?", jobUuid);
            if (j != null && JobState.RUNNING.db().equals(j.str("state"))) {
                jobs.finish(jobUuid, JobState.FAILED, null, "Interrupted by a management server restart. Run setupVoicePbx with the PBX id to resume: finished steps are skipped.");
            }
        } catch (RuntimeException e) {
            LOG.debug("PBX job {} not refreshed: {}", jobUuid, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListVoicePbxsCmd.class);
        cmds.add(ListVoicePbxExtensionsCmd.class);
        cmds.add(SetupVoicePbxCmd.class);
        cmds.add(ConfigureVoicePbxCmd.class);
        cmds.add(CreateVoiceAtaConfigCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return PbxService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {WatchdogMinutes, WatchdogSince};
    }
}
