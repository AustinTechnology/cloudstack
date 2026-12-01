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
package org.apache.cloudstack.voice.core;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.voice.carrier.TestResult;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.core.api.command.AddVoiceProviderCmd;
import org.apache.cloudstack.voice.core.api.command.CreateVoiceAssignmentCmd;
import org.apache.cloudstack.voice.core.api.command.DeleteVoiceProviderCmd;
import org.apache.cloudstack.voice.core.api.command.EndVoiceAssignmentCmd;
import org.apache.cloudstack.voice.core.api.command.ImportVoiceAssignmentsCmd;
import org.apache.cloudstack.voice.core.api.command.ListVoiceAssignmentsCmd;
import org.apache.cloudstack.voice.core.api.command.ListVoiceEventsCmd;
import org.apache.cloudstack.voice.core.api.command.ListVoiceJobsCmd;
import org.apache.cloudstack.voice.core.api.command.ListVoiceLimitsCmd;
import org.apache.cloudstack.voice.core.api.command.ListVoiceProvidersCmd;
import org.apache.cloudstack.voice.core.api.command.ListVoiceSyncStatusCmd;
import org.apache.cloudstack.voice.core.api.command.RegisterVoicePbxCmd;
import org.apache.cloudstack.voice.core.api.command.RevealVoicePbxAdminPasswordCmd;
import org.apache.cloudstack.voice.core.api.command.RunVoiceSyncCmd;
import org.apache.cloudstack.voice.core.api.command.TestVoicePbxCmd;
import org.apache.cloudstack.voice.core.api.command.TestVoiceProviderCmd;
import org.apache.cloudstack.voice.core.api.command.UnregisterVoicePbxCmd;
import org.apache.cloudstack.voice.core.api.command.UpdateVoicePbxCmd;
import org.apache.cloudstack.voice.core.api.command.UpdateVoiceProviderCmd;
import org.apache.cloudstack.voice.core.api.command.VoidVoiceAssignmentCmd;
import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentImportResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentImportRowResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceEventResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceJobResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceLimitResponse;
import org.apache.cloudstack.voice.core.api.response.VoicePbxResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceProviderResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceProviderTestResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceSecretResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceSyncStatusResponse;
import org.apache.cloudstack.voice.spi.AssignmentRow;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobRefresher;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.ResourceOwnerResolver;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.cloudstack.voice.yeastar.YeastarReads;
import org.apache.cloudstack.voice.yeastar.YeastarSession;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Voice core manager (DESIGN 1.1, 5.1): carrier providers, dated assignments, limits, History, jobs, sync status and the PBX registry. Role
 * rules: admin-only commands use {@code authorized={Admin}}; read commands allow Admin, DomainAdmin and User and then check, in code, that the
 * subject belongs to a domain the caller may see and that {@code voice.enabled} is true for it. Vendor failures reach the caller as
 * {@link ServerApiException}, because a CloudRuntimeException is shown as "Internal error executing command".
 */
public class VoiceCoreManagerImpl extends ManagerBase implements VoiceCoreService, Configurable {
    private static final Logger LOG = LogManager.getLogger(VoiceCoreManagerImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> PBX_KINDS = new LinkedHashSet<>(java.util.Arrays.asList("yeastar_pse", "3cx", "ata", "other"));
    private static final Set<String> SKIP_STATUS = new LinkedHashSet<>(java.util.Arrays.asList("proposed", "unconfirmed", "?", "skip"));
    /** Default start of an imported assignment: 00:00 AEST on 28 Nov 2026, so the history shown from OTW's current cycle is attributed. */
    static final Instant SEED_FROM = Instant.parse("2026-11-27T14:00:00Z");

    @Inject
    private ProviderStore providers;
    @Inject
    private AssignmentServiceImpl assignments;
    @Inject
    private LimitServiceImpl limits;
    @Inject
    private SyncSchedulerImpl scheduler;
    @Inject
    private PbxDirectoryImpl pbxDirectory;
    @Inject
    private HistoryService history;
    @Inject
    private VoiceServices services;
    @Inject
    private DomainDao domainDao;
    @Inject
    private AccountManager accountManager;
    @Inject
    private VoiceAccess access;
    @Inject
    private com.cloud.domain.dao.DomainDetailsDao domainDetailsDao;
    @Autowired(required = false)
    private List<VoiceCarrierDriver> drivers;
    @Autowired(required = false)
    private List<ResourceOwnerResolver> resolvers;
    @Autowired(required = false)
    private List<JobRefresher> refreshers;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    @Override
    public boolean start() {
        scheduler.start();
        return true;
    }

    @Override
    public boolean stop() {
        scheduler.stop();
        pbxDirectory.closeAll();
        return true;
    }

    // ---------------------------------------------------------------- caller helpers

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private boolean isRootAdmin() {
        return access.isRootAdmin();
    }

    private void requireRootAdmin() {
        if (!isRootAdmin()) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this");
        }
    }

    private boolean mayRead(Long domainId) {
        return access.mayRead(domainId);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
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

    /** Accepts {@code 2026-11-27T14:00:00Z} and the shorter {@code 2026-11-27T14:00Z}, with or without an offset. */
    static Instant parseInstant(String s) {
        try {
            return Instant.parse(s);
        } catch (java.time.format.DateTimeParseException e) {
            try {
                return java.time.OffsetDateTime.parse(s).toInstant();
            } catch (java.time.format.DateTimeParseException e2) {
                throw refuse("Not a date-time: " + s);
            }
        }
    }

    private DomainVO domainByAny(String idOrPathOrName) {
        if (StringUtils.isBlank(idOrPathOrName)) {
            return null;
        }
        DomainVO d = domainDao.findByUuid(idOrPathOrName);
        if (d == null) {
            String path = idOrPathOrName.startsWith("/") ? idOrPathOrName : "/" + idOrPathOrName;
            d = domainDao.findDomainByPath(path.endsWith("/") ? path : path + "/");
        }
        return d;
    }

    private DomainVO requireDomain(String id) {
        DomainVO d = domainByAny(id);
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

    // ---------------------------------------------------------------- providers

    private static VoiceProviderResponse toResponse(ProviderStore.Provider p) {
        VoiceProviderResponse r = new VoiceProviderResponse();
        r.setId(p.uuid);
        r.setName(p.name);
        r.setType(p.type);
        r.setAccountRef(p.accountRef);
        r.setNetsipAccount(p.netsipAccount);
        r.setBaseUrl(p.baseUrl);
        r.setUsername(p.username);
        r.setHasPassword(p.hasPassword);
        r.setEnabled(p.enabled);
        r.setLastOk(date(p.lastOk));
        r.setLastError(p.lastError);
        r.setCreated(date(p.created));
        return r;
    }

    @Override
    public List<VoiceProviderResponse> listProviders(String id) {
        List<VoiceProviderResponse> out = new ArrayList<>();
        for (ProviderStore.Provider p : providers.list(id)) {
            out.add(toResponse(p));
        }
        return out;
    }

    @Override
    public VoiceProviderResponse addProvider(String name, String type, String accountRef, String netsipAccount, String baseUrl, String username, String password, Boolean enabled) {
        try {
            ProviderStore.Provider p = providers.add(name, type, accountRef, netsipAccount, baseUrl, username, password, enabled == null || enabled);
            event(EVENT_PROVIDER_ADD, "Added Voice provider " + name + " (account " + accountRef + ")");
            history.record("provider", p.uuid, EVENT_PROVIDER_ADD, "Provider added", callerUserId());
            if (enabled == null || enabled) {
                runEveryStreamSoon();
            }
            return toResponse(p);
        } catch (CloudRuntimeException e) {
            throw refuse(e.getMessage());
        }
    }

    @Override
    public VoiceProviderResponse updateProvider(String id, String name, String accountRef, String netsipAccount, String baseUrl, String username, String password, Boolean enabled) {
        try {
            ProviderStore.Provider before = providers.find(id);
            ProviderStore.Provider p = providers.update(id, name, accountRef, netsipAccount, baseUrl, username, password, enabled);
            if (before != null && !before.enabled && Boolean.TRUE.equals(enabled)) {
                runEveryStreamSoon();
            }
            event(EVENT_PROVIDER_UPDATE, "Updated Voice provider " + p.name + (StringUtils.isEmpty(password) ? "" : " (credentials changed)"));
            history.record("provider", id, EVENT_PROVIDER_UPDATE, StringUtils.isEmpty(password) ? "Provider updated" : "Provider updated, credentials changed", callerUserId());
            return toResponse(p);
        } catch (CloudRuntimeException e) {
            throw refuse(e.getMessage());
        }
    }

    /**
     * A provider added (or enabled) after the management server started would otherwise wait one full interval per stream: 24 hours for
     * did_routing, which is the only stream that reads each number's emergency location. Every stream runs once now; the call budget orders them.
     */
    private void runEveryStreamSoon() {
        if (scheduler == null) {
            return;
        }
        for (String stream : scheduler.streams()) {
            if (!SyncScheduler.ON_REQUEST.contains(stream)) {
                scheduler.runNow(stream);
            }
        }
    }

    @Override
    public boolean deleteProvider(String id) {
        ProviderStore.Provider p = providers.find(id);
        if (p == null) {
            throw refuse("Voice provider not found");
        }
        providers.delete(id);
        event(EVENT_PROVIDER_DELETE, "Removed Voice provider " + p.name);
        history.record("provider", id, EVENT_PROVIDER_DELETE, "Provider removed", callerUserId());
        return true;
    }

    @Override
    public VoiceProviderTestResponse testProvider(String id) {
        VoiceProvider p = providers.loadByUuid(id);
        if (p == null) {
            throw refuse("Voice provider not found");
        }
        VoiceCarrierDriver driver = null;
        for (VoiceCarrierDriver d : drivers == null ? new ArrayList<VoiceCarrierDriver>() : drivers) {
            if (d.type().equals(p.type)) {
                driver = d;
            }
        }
        if (driver == null) {
            throw refuse("No carrier driver for type " + p.type);
        }
        TestResult t = driver.test(p);
        providers.markResult(p.id, t.ok, t.message);
        VoiceProviderTestResponse r = new VoiceProviderTestResponse();
        r.setOk(t.ok);
        r.setAccount(t.account);
        r.setNetsipAccount(t.netsipAccount);
        r.setMessage(t.message);
        return r;
    }

    // ---------------------------------------------------------------- assignments

    private VoiceAssignmentResponse toResponse(AssignmentRow a) {
        VoiceAssignmentResponse r = new VoiceAssignmentResponse();
        r.setId(a.uuid);
        r.setSubjectType(a.subjectType.db());
        r.setSubjectKey(a.subjectKey);
        if (a.providerId != null) {
            Row row = VoiceDb.queryOne("SELECT uuid FROM cloud.voice_provider WHERE id = ?", a.providerId);
            r.setProviderId(row == null ? null : row.str("uuid"));
        }
        r.setShared(a.shared);
        r.setDomainId(domainUuid(a.domainId));
        r.setDomainName(domainName(a.domainId));
        r.setValidFrom(date(a.validFrom));
        r.setValidTo(date(a.validTo));
        r.setVoided(date(a.voided));
        r.setVoidReason(a.voidReason);
        return r;
    }

    private Long providerIdOf(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        Row r = VoiceDb.queryOne("SELECT id FROM cloud.voice_provider WHERE uuid = ? AND removed IS NULL", uuid);
        if (r == null) {
            throw refuse("Voice provider not found: " + uuid);
        }
        return r.lng("id");
    }

    private static SubjectType subjectType(String s) {
        try {
            return SubjectType.fromDb(s);
        } catch (IllegalArgumentException e) {
            throw refuse("Unknown subject type '" + s + "'; use trunk, did, dialplan, callflow, ipnd_location or pbx");
        }
    }

    @Override
    public List<VoiceAssignmentResponse> listAssignments(String subjectType, String domainId) {
        Long domain = StringUtils.isBlank(domainId) ? null : requireDomain(domainId).getId();
        SubjectType t = StringUtils.isBlank(subjectType) ? null : subjectType(subjectType);
        List<VoiceAssignmentResponse> out = new ArrayList<>();
        for (AssignmentRow a : assignments.list(t, domain)) {
            if (mayRead(a.domainId)) {
                out.add(toResponse(a));
            }
        }
        return out;
    }

    @Override
    public VoiceAssignmentResponse createAssignment(String subjectType, String subjectKey, String providerId, String domainId, Boolean shared, Date validFrom,
            Boolean replace) {
        SubjectType t = subjectType(subjectType);
        DomainVO d = requireDomain(domainId);
        Instant from = validFrom == null ? Instant.now() : validFrom.toInstant();
        Row ended = Boolean.TRUE.equals(replace) ? endForChange(t, subjectKey, d, from) : null;
        try {
            AssignmentRow a = assignments.assign(t, providerIdOf(providerId), subjectKey, d.getId(), Boolean.TRUE.equals(shared), from, callerUserId());
            event(EVENT_ASSIGN_CREATE, "Assigned " + t.db() + " " + subjectKey + " to domain " + d.getName() + " from " + from);
            history.record(t.db(), subjectKey, EVENT_ASSIGN_CREATE, "Assigned to domain " + d.getName() + " from " + from, callerUserId());
            return toResponse(a);
        } catch (CloudRuntimeException e) {
            if (ended != null) {
                // put the previous owner back: the change did not happen
                VoiceDb.update("UPDATE cloud.voice_assignment SET valid_to = NULL WHERE uuid = ? AND valid_to = ?", ended.str("uuid"), from);
            }
            throw refuse(e.getMessage());
        }
    }

    /**
     * "Change domain": ends the subject's own open assignment at {@code from} so the new one can start there. Rows are never edited otherwise, so the
     * previous owner stays in the history. Refused when the subject is already this domain's, or when a later assignment exists. A number owned only
     * through a range pattern has no row of its own: the new exact row simply takes precedence. Returns the ended row, or null.
     */
    private Row endForChange(SubjectType t, String subjectKey, DomainVO d, Instant from) {
        if (VoiceDb.queryOne("SELECT id FROM cloud.voice_assignment WHERE subject_type = ? AND subject_key = ? AND voided IS NULL AND valid_from > ? LIMIT 1",
                t.db(), subjectKey, from) != null) {
            throw refuse(t.db() + " " + subjectKey + " has an assignment starting after " + from + "; void it or choose a later date");
        }
        Row cur = VoiceDb.queryOne("SELECT uuid, provider_id, domain_id FROM cloud.voice_assignment WHERE subject_type = ? AND subject_key = ? AND voided IS NULL "
                + "AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?) ORDER BY valid_from DESC LIMIT 1", t.db(), subjectKey, from, from);
        if (cur == null) {
            return null;
        }
        if (cur.lng("domain_id", 0) == d.getId()) {
            throw refuse(t.db() + " " + subjectKey + " is already assigned to " + d.getName());
        }
        if (!assignments.end(t, cur.lng("provider_id"), subjectKey, from, callerUserId())) {
            throw refuse("The current assignment of " + t.db() + " " + subjectKey + " has an end date already; end or void it first");
        }
        String was = domainName(cur.lng("domain_id", 0));
        event(EVENT_ASSIGN_END, "Ended assignment of " + t.db() + " " + subjectKey + " to " + was + " at " + from + " (moved to " + d.getName() + ")");
        history.record(t.db(), subjectKey, EVENT_ASSIGN_END, "Moved from domain " + was + " to " + d.getName() + " at " + from, callerUserId());
        return cur;
    }

    @Override
    public boolean endAssignment(String id, Date at) {
        AssignmentRow a = assignments.findByUuid(id);
        if (a == null) {
            throw refuse("Assignment not found");
        }
        Instant when = at == null ? Instant.now() : at.toInstant();
        boolean ok = assignments.end(a.subjectType, a.providerId, a.subjectKey, when, callerUserId());
        if (ok) {
            event(EVENT_ASSIGN_END, "Ended assignment of " + a.subjectType.db() + " " + a.subjectKey + " at " + when);
            history.record(a.subjectType.db(), a.subjectKey, EVENT_ASSIGN_END, "Assignment ended at " + when, callerUserId());
        }
        return ok;
    }

    @Override
    public boolean voidAssignment(String id, String reason) {
        AssignmentRow a = assignments.findByUuid(id);
        if (a == null) {
            throw refuse("Assignment not found");
        }
        try {
            assignments.voidRow(id, reason, callerUserId());
        } catch (CloudRuntimeException e) {
            throw refuse(e.getMessage());
        }
        event(EVENT_ASSIGN_VOID, "Voided assignment of " + a.subjectType.db() + " " + a.subjectKey + ": " + reason);
        history.record(a.subjectType.db(), a.subjectKey, EVENT_ASSIGN_VOID, "Assignment voided: " + reason, callerUserId());
        return true;
    }

    @Override
    public VoiceAssignmentImportResponse importAssignments(String json, Boolean dryRunArg) {
        boolean dryRun = dryRunArg == null || dryRunArg;
        JsonNode rows;
        try {
            rows = MAPPER.readTree(json);
        } catch (IOException e) {
            throw refuse("The import is not valid JSON");
        }
        if (rows == null || !rows.isArray()) {
            throw refuse("The import must be a JSON array of rows");
        }
        VoiceAssignmentImportResponse resp = new VoiceAssignmentImportResponse();
        List<VoiceAssignmentImportRowResponse> out = new ArrayList<>();
        int create = 0;
        int conflict = 0;
        int unknown = 0;
        int skipped = 0;
        for (JsonNode n : rows) {
            VoiceAssignmentImportRowResponse r = new VoiceAssignmentImportRowResponse();
            String type = n.path("subject_type").asText("");
            String key = n.path("subject_key").asText("");
            String dom = n.path("domain").asText("");
            r.setSubjectType(type);
            r.setSubjectKey(key);
            r.setDomain(dom);
            out.add(r);
            String status = n.path("status").asText("").trim().toLowerCase(Locale.ROOT);
            if (SKIP_STATUS.contains(status) || dom.startsWith("?") || key.isEmpty()) {
                r.setOutcome("skipped");
                r.setMessage(key.isEmpty() ? "no subject key" : "not confirmed (" + (status.isEmpty() ? dom : status) + ")");
                skipped++;
                continue;
            }
            SubjectType st;
            try {
                st = SubjectType.fromDb(type);
            } catch (IllegalArgumentException e) {
                r.setOutcome("invalid");
                r.setMessage("unknown subject type");
                skipped++;
                continue;
            }
            DomainVO d = domainByAny(dom);
            if (d == null) {
                r.setOutcome("unknowndomain");
                r.setMessage("domain not found");
                unknown++;
                continue;
            }
            Instant from = n.hasNonNull("valid_from") ? parseInstant(n.get("valid_from").asText()) : SEED_FROM;
            Long existing = assignments.resolve(st, key, from);
            if (existing != null && existing == d.getId()) {
                r.setOutcome("skipped");
                r.setMessage("already assigned to this domain");
                skipped++;
                continue;
            }
            if (existing != null && VoiceDb.queryOne("SELECT id FROM cloud.voice_assignment WHERE subject_type = ? AND subject_key = ? AND voided IS NULL AND (valid_to IS NULL OR valid_to > ?) LIMIT 1",
                    st.db(), key, from) != null) {
                r.setOutcome("conflict");
                r.setMessage("assigned to another domain (" + domainName(existing) + ")");
                conflict++;
                continue;
            }
            if (dryRun) {
                r.setOutcome("create");
                create++;
                continue;
            }
            try {
                assignments.assign(st, null, key, d.getId(), n.path("shared").asBoolean(false), from, callerUserId());
                r.setOutcome("created");
                create++;
                String offering = n.path("offering").asText("");
                if (st == SubjectType.TRUNK && !offering.isEmpty()) {
                    r.setMessage(startOffering(key, offering, from));
                }
            } catch (CloudRuntimeException e) {
                r.setOutcome("conflict");
                r.setMessage(e.getMessage());
                conflict++;
            }
        }
        resp.setDryRun(dryRun);
        resp.setTotal(out.size());
        resp.setCreate(create);
        resp.setConflict(conflict);
        resp.setUnknownDomain(unknown);
        resp.setSkipped(skipped);
        resp.setRows(out);
        if (!dryRun) {
            event(EVENT_ASSIGN_IMPORT, "Imported " + create + " assignments (" + conflict + " conflicts, " + unknown + " unknown domains)");
        }
        return resp;
    }

    /** Starts a seeded trunk's dated offering row through the rating and numbers lanes, when they are installed. */
    private String startOffering(String sipUser, String offering, Instant from) {
        try {
            TrunkRef t = services.trunks().find(sipUser);
            if (t == null) {
                return "offering not started: trunk " + sipUser + " is not synced yet";
            }
            Row o = VoiceDb.tableExists("voice_offering") ? VoiceDb.queryOne("SELECT id FROM cloud.voice_offering WHERE (uuid = ? OR name = ?) AND removed IS NULL", offering, offering) : null;
            if (o == null) {
                return "offering not started: offering '" + offering + "' not found";
            }
            services.offerings().startTrunkOffering(t.id, o.lng("id", 0), from, callerUserId());
            return null;
        } catch (UnsupportedOperationException e) {
            return "offering not started: " + e.getMessage();
        }
    }

    // ---------------------------------------------------------------- limits

    private String limitSource(long domainId, LimitType t) {
        ConfigKey<Integer> key = keyOf(t);
        if (domainDetailsDao.findDetail(domainId, key.key()) != null) {
            return "domain";
        }
        String global = key.value() == null ? null : String.valueOf(key.value());
        return global != null && !global.equals(key.defaultValue()) ? "global" : "default";
    }

    private static ConfigKey<Integer> keyOf(LimitType t) {
        switch (t) {
            case TRUNKS:
                return VoiceConfig.LimitTrunks;
            case DIDS:
                return VoiceConfig.LimitDids;
            case CHANNELS:
                return VoiceConfig.LimitChannels;
            case PBXS:
                return VoiceConfig.LimitPbxs;
            default:
                return VoiceConfig.LimitPhones;
        }
    }

    @Override
    public List<VoiceLimitResponse> listLimits(String domainId) {
        List<Long> domains = new ArrayList<>();
        if (StringUtils.isNotBlank(domainId)) {
            domains.add(requireDomain(domainId).getId());
        } else {
            // the caller's own domain; another domain only by asking for it with domainid (D13: an admin used to get every domain here)
            domains.add(access.callerDomainId());
        }
        List<VoiceLimitResponse> out = new ArrayList<>();
        for (Long d : domains) {
            if (!mayRead(d)) {
                continue;
            }
            Map<LimitType, Long> usage = limits.usage(d);
            for (LimitType t : LimitType.values()) {
                VoiceLimitResponse r = new VoiceLimitResponse();
                r.setDomainId(domainUuid(d));
                r.setDomainName(domainName(d));
                r.setType(t.name().toLowerCase(Locale.ROOT));
                r.setKey(t.key());
                r.setUsed(usage.get(t));
                r.setMax(limits.max(d, t));
                r.setSource(limitSource(d, t));
                out.add(r);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- History and jobs

    private Long ownerDomain(String resourceType, String resourceUuid) {
        if ("pbx".equals(resourceType)) {
            OwnerRef o = assignments.owner(SubjectType.PBX, null, resourceUuid, Instant.now());
            return o == null ? null : o.domainId;
        }
        for (ResourceOwnerResolver r : resolvers == null ? new ArrayList<ResourceOwnerResolver>() : resolvers) {
            if (r.handles(resourceType)) {
                return r.domainOf(resourceType, resourceUuid);
            }
        }
        return null;
    }

    private boolean mayReadResource(String resourceType, String resourceUuid) {
        return isRootAdmin() || mayRead(ownerDomain(resourceType, resourceUuid));
    }

    private String username(Long userId) {
        if (userId == null) {
            return null;
        }
        try {
            User u = accountManager.getUserIncludingRemoved(userId);
            return u == null ? null : u.getUsername();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public List<VoiceEventResponse> listEvents(String resourceType, String resourceId) {
        List<VoiceEventResponse> out = new ArrayList<>();
        if (!mayReadResource(resourceType, resourceId)) {
            return out;
        }
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_event WHERE resource_type = ? AND resource_uuid = ? ORDER BY created DESC, id DESC LIMIT 500", resourceType, resourceId)) {
            VoiceEventResponse e = new VoiceEventResponse();
            e.setId(r.str("uuid"));
            e.setResourceType(r.str("resource_type"));
            e.setResourceId(r.str("resource_uuid"));
            e.setEventType(r.str("event_type"));
            e.setDescription(r.str("description"));
            e.setUsername(username(r.lng("user_id")));
            e.setCreated(date(r.instant("created")));
            out.add(e);
        }
        return out;
    }

    @Override
    public List<VoiceJobResponse> listJobs(String resourceType, String resourceId) {
        List<VoiceJobResponse> out = new ArrayList<>();
        if (!mayReadResource(resourceType, resourceId)) {
            return out;
        }
        refreshUnfinished(resourceType, resourceId);
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_job WHERE resource_type = ? AND resource_uuid = ? ORDER BY started DESC, id DESC LIMIT 200", resourceType, resourceId)) {
            VoiceJobResponse j = new VoiceJobResponse();
            j.setId(r.str("uuid"));
            j.setResourceType(r.str("resource_type"));
            j.setResourceId(r.str("resource_uuid"));
            j.setKind(r.str("kind"));
            j.setState(r.str("state"));
            j.setMode(r.str("mode"));
            j.setVendorRef(r.str("vendor_ref"));
            j.setSteps(r.str("steps_json"));
            j.setRequest(r.str("request_redacted"));
            j.setResult(r.str("result"));
            j.setError(r.str("error"));
            j.setStarted(date(r.instant("started")));
            j.setEnded(date(r.instant("ended")));
            out.add(j);
        }
        return out;
    }

    /** Unfinished jobs from the last day are re-read through the lane that owns their kind. */
    private void refreshUnfinished(String resourceType, String resourceId) {
        if (refreshers == null || refreshers.isEmpty()) {
            return;
        }
        for (Row r : VoiceDb.query("SELECT uuid, kind FROM cloud.voice_job WHERE resource_type = ? AND resource_uuid = ? AND state IN (?, ?) AND started > ?",
                resourceType, resourceId, JobState.RUNNING.db(), JobState.TIMED_OUT.db(), Instant.now().minusSeconds(86400))) {
            for (JobRefresher jr : refreshers) {
                if (jr.handles(r.str("kind"))) {
                    jr.refresh(r.str("uuid"));
                }
            }
        }
    }

    // ---------------------------------------------------------------- sync

    @Override
    public boolean runSync(String stream) {
        return scheduler.runNow(stream);
    }

    @Override
    public List<VoiceSyncStatusResponse> listSyncStatus() {
        List<VoiceSyncStatusResponse> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_sync_cursor ORDER BY stream, target_id")) {
            VoiceSyncStatusResponse s = new VoiceSyncStatusResponse();
            s.setStream(r.str("stream"));
            s.setTargetId(r.lng("target_id"));
            s.setLastRun(date(r.instant("last_run")));
            s.setLastOk(date(r.instant("last_ok")));
            s.setLastError(r.str("last_error"));
            s.setConsecutiveFailures(r.integer("consecutive_failures", 0));
            out.add(s);
        }
        return out;
    }

    // ---------------------------------------------------------------- PBX registry

    private Row pbxRow(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_pbx WHERE uuid = ? AND removed IS NULL", uuid);
        if (r == null) {
            throw refuse("PBX not found");
        }
        return r;
    }

    private VoicePbxResponse toPbxResponse(Row r) {
        VoicePbxResponse p = new VoicePbxResponse();
        p.setId(r.str("uuid"));
        p.setKind(r.str("kind"));
        p.setName(r.str("name"));
        p.setVmId(r.str("vm_uuid"));
        p.setBaseUrl(r.str("base_url"));
        p.setTlsPinned(r.str("tls_sha256") != null);
        p.setHasApiCredentials(r.str("api_client_id_enc") != null && r.str("api_secret_enc") != null);
        p.setHasAdminPassword(r.str("admin_password_enc") != null);
        p.setAdminUsername(r.str("admin_username"));
        p.setVersion(r.str("version"));
        p.setHealth(r.str("health"));
        p.setSetupState(r.str("setup_state"));
        p.setLastSync(date(r.instant("last_sync")));
        OwnerRef o = assignments.owner(SubjectType.PBX, null, r.str("uuid"), Instant.now());
        if (o != null) {
            p.setDomainId(domainUuid(o.domainId));
            p.setDomainName(domainName(o.domainId));
        }
        return p;
    }

    @Override
    public VoicePbxResponse registerPbx(String name, String kind, String vmId, String baseUrl, String tlsSha256, String apiClientId, String apiSecret, String domainId, String version, String adminUsername) {
        if (!PBX_KINDS.contains(kind)) {
            throw refuse("Unknown PBX kind '" + kind + "'; use yeastar_pse, 3cx, ata or other");
        }
        if (baseUrl != null && !baseUrl.startsWith("https://")) {
            throw refuse("The PBX API base URL must be https");
        }
        if (StringUtils.isNotBlank(apiClientId) != StringUtils.isNotBlank(apiSecret)) {
            throw refuse("Supply both the API Client ID and Secret, or neither");
        }
        final DomainVO domain = StringUtils.isBlank(domainId) ? null : requireDomain(domainId);
        final String uuid = UUID.randomUUID().toString();
        Runnable insert = () -> VoiceDb.insert("INSERT INTO cloud.voice_pbx (uuid, kind, name, vm_uuid, base_url, tls_sha256, api_client_id_enc, api_secret_enc, version, setup_state, created, admin_username) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                uuid, kind, name, StringUtils.trimToNull(vmId), baseUrl == null ? null : baseUrl.replaceAll("/+$", ""),
                StringUtils.trimToNull(org.apache.cloudstack.voice.yeastar.PinnedTls.normalise(tlsSha256)),
                StringUtils.isBlank(apiClientId) ? null : DBEncryptionUtil.encrypt(apiClientId), StringUtils.isBlank(apiSecret) ? null : DBEncryptionUtil.encrypt(apiSecret),
                version, "none", Instant.now(), StringUtils.trimToNull(adminUsername));
        if (domain == null) {
            insert.run();
        } else {
            limits.checkedCreate(domain.getId(), LimitType.PBXS, 1, () -> {
                insert.run();
                return null;
            });
            assignments.assign(SubjectType.PBX, null, uuid, domain.getId(), false, Instant.now(), callerUserId());
        }
        event(EVENT_PBX_REGISTER, "Registered PBX " + name + " (" + kind + ")");
        history.record("pbx", uuid, EVENT_PBX_REGISTER, "PBX registered" + (domain == null ? "" : " for domain " + domain.getName()), callerUserId());
        return toPbxResponse(pbxRow(uuid));
    }

    @Override
    public VoicePbxResponse updatePbx(String id, String name, String baseUrl, String tlsSha256, String apiClientId, String apiSecret, String adminUsername) {
        Row cur = pbxRow(id);
        if (baseUrl != null && !baseUrl.startsWith("https://")) {
            throw refuse("The PBX API base URL must be https");
        }
        boolean creds = StringUtils.isNotBlank(apiClientId) && StringUtils.isNotBlank(apiSecret);
        if (StringUtils.isNotBlank(apiClientId) != StringUtils.isNotBlank(apiSecret)) {
            throw refuse("Supply both the API Client ID and Secret, or neither");
        }
        VoiceDb.update("UPDATE cloud.voice_pbx SET name = COALESCE(?, name), base_url = COALESCE(?, base_url), tls_sha256 = COALESCE(?, tls_sha256), "
                + "api_client_id_enc = COALESCE(?, api_client_id_enc), api_secret_enc = COALESCE(?, api_secret_enc), admin_username = COALESCE(?, admin_username) WHERE uuid = ? AND removed IS NULL",
                name, baseUrl == null ? null : baseUrl.replaceAll("/+$", ""), StringUtils.trimToNull(org.apache.cloudstack.voice.yeastar.PinnedTls.normalise(tlsSha256)),
                creds ? DBEncryptionUtil.encrypt(apiClientId) : null, creds ? DBEncryptionUtil.encrypt(apiSecret) : null, StringUtils.trimToNull(adminUsername), id);
        if (creds && "yeastar_pse".equals(cur.str("kind")) && ("pending".equals(cur.str("setup_state")) || "running".equals(cur.str("setup_state")) || "failed".equals(cur.str("setup_state")))) {
            VoiceDb.update("UPDATE cloud.voice_pbx SET setup_state = 'completed' WHERE uuid = ?", id);
        }
        pbxDirectory.invalidate(cur.lng("id", 0));
        event(EVENT_PBX_UPDATE, "Updated PBX " + cur.str("name") + (creds ? " (API credentials changed)" : ""));
        history.record("pbx", id, EVENT_PBX_UPDATE, creds ? "PBX updated, API credentials changed" : "PBX updated", callerUserId());
        return toPbxResponse(pbxRow(id));
    }

    @Override
    public boolean unregisterPbx(String id) {
        Row cur = pbxRow(id);
        pbxDirectory.invalidate(cur.lng("id", 0));
        VoiceDb.update("UPDATE cloud.voice_pbx SET removed = ? WHERE uuid = ? AND removed IS NULL", Instant.now(), id);
        assignments.end(SubjectType.PBX, null, id, Instant.now(), callerUserId());
        event(EVENT_PBX_UNREGISTER, "Unregistered PBX " + cur.str("name"));
        history.record("pbx", id, EVENT_PBX_UNREGISTER, "PBX unregistered", callerUserId());
        return true;
    }

    @Override
    public VoicePbxResponse testPbx(String id) {
        Row cur = pbxRow(id);
        YeastarSession s;
        try {
            s = pbxDirectory.get(cur.lng("id", 0));
            YeastarReads reads = new YeastarReads(s);
            YeastarReads.SystemInfo info = reads.systemInformation();
            YeastarReads.Capacity cap = reads.systemCapacity();
            ObjectNode capJson = MAPPER.createObjectNode();
            capJson.put("extensions", cap.extensionCapacity);
            capJson.put("extensions_used", cap.extensionUsed);
            capJson.put("concurrent", cap.concurrentCapacity);
            VoiceDb.update("UPDATE cloud.voice_pbx SET version = ?, capacity_json = ?, health = 'ok', last_sync = ? WHERE uuid = ?", info.firmware, capJson.toString(), Instant.now(), id);
        } catch (CloudRuntimeException e) {
            throw refuse("PBX test failed: " + e.getMessage());
        }
        return toPbxResponse(pbxRow(id));
    }

    @Override
    public VoiceSecretResponse revealPbxAdminPassword(String id) {
        requireRootAdmin();
        Row cur = pbxRow(id);
        String enc = cur.str("admin_password_enc");
        if (enc == null) {
            throw refuse("No admin password is stored for this PBX");
        }
        String value = DBEncryptionUtil.decrypt(enc);
        // the value goes only into the response; the event and History row say who revealed it, never what
        event(EVENT_PBX_SECRET_REVEAL, "Revealed the admin password of PBX " + cur.str("name"));
        history.record("pbx", id, EVENT_PBX_SECRET_REVEAL, "Admin password revealed", callerUserId());
        VoiceSecretResponse r = new VoiceSecretResponse();
        r.setValue(value);
        return r;
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(AddVoiceProviderCmd.class);
        cmds.add(UpdateVoiceProviderCmd.class);
        cmds.add(DeleteVoiceProviderCmd.class);
        cmds.add(ListVoiceProvidersCmd.class);
        cmds.add(TestVoiceProviderCmd.class);
        cmds.add(ListVoiceAssignmentsCmd.class);
        cmds.add(CreateVoiceAssignmentCmd.class);
        cmds.add(EndVoiceAssignmentCmd.class);
        cmds.add(VoidVoiceAssignmentCmd.class);
        cmds.add(ImportVoiceAssignmentsCmd.class);
        cmds.add(ListVoiceLimitsCmd.class);
        cmds.add(ListVoiceEventsCmd.class);
        cmds.add(ListVoiceJobsCmd.class);
        cmds.add(RunVoiceSyncCmd.class);
        cmds.add(ListVoiceSyncStatusCmd.class);
        cmds.add(RegisterVoicePbxCmd.class);
        cmds.add(UpdateVoicePbxCmd.class);
        cmds.add(UnregisterVoicePbxCmd.class);
        cmds.add(TestVoicePbxCmd.class);
        cmds.add(RevealVoicePbxAdminPasswordCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return VoiceCoreService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return VoiceConfig.all();
    }
}
