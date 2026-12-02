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
package org.apache.cloudstack.recoverylabs.core;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.recoverylabs.core.RlModel.HistoryRow;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.core.api.command.AddRecoveryLabSourceCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.CancelRecoveryLabRunCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.CreateRecoveryLabCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.CreateRecoveryLabJobCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.DeleteRecoveryLabCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.DeleteRecoveryLabJobCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.DeleteRecoveryLabSourceCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabBackupObjectsCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabCapacityCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabHistoryCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabJobsCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabOrphansCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabRunVmsCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabRunsCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabSourcesCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.ListRecoveryLabsCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.PurgeRecoveryLabOrphanCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.StartRecoveryLabRunCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.TestRecoveryLabSourceCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.UpdateRecoveryLabCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.UpdateRecoveryLabJobCmd;
import org.apache.cloudstack.recoverylabs.core.api.command.UpdateRecoveryLabSourceCmd;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabBackupObjectResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabCapacityResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabHistoryResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabJobResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabOrphanResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabRunResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabRunVmResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabSourceResponse;
import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.recoverylabs.core.vbr.VspcClient;
import org.apache.cloudstack.recoverylabs.engine.Admission;
import org.apache.cloudstack.recoverylabs.engine.RunEngineManager;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger;
import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.crypt.DBEncryptionUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The Recovery Labs core manager (DESIGN 12.1 commands 1-22): sources, labs, verification jobs, runs, History, capacity and orphans. Role rules:
 * admin-only commands carry {@code authorized = {Admin}} and call {@code requireRootAdmin}; scoped reads allow Admin, DomainAdmin and User and then
 * check, in code, that the row belongs to a domain the caller may see and that {@code recoverylabs.enabled} is true for it. Failures reach the caller
 * as {@link ServerApiException}, because a plain runtime exception is shown as "Internal error executing command".
 */
public class RecoveryLabManagerImpl extends ManagerBase implements RecoveryLabService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(RecoveryLabManagerImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int[] REQUIRED_RESTORE_CODES = {20304, 21902};

    @Inject
    private RlStore store;
    @Inject
    private HistoryService history;
    @Inject
    private RlAccess access;
    @Inject
    private RlServices services;
    @Inject
    private RunEngineManager engines;
    @Inject
    private DomainDao domainDao;
    @Inject
    private AccountManager accountManager;
    @Autowired(required = false)
    private org.apache.cloudstack.halopsa.spi.CustomerMappingService mapping;

    /** Opens a VBR client; replaced by tests. */
    public interface VbrFactory {
        VbrRestClient open(Source s, String password);
    }

    private VbrFactory vbrFactory = (s, pw) -> {
        try {
            return new VbrRestClient(s.url, VbrRestClient.DEFAULT_API_VERSION, s.username, pw, Boolean.TRUE.equals(RlConfig.VbrValidateSsl.value()), 30);
        } catch (java.security.GeneralSecurityException e) {
            throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, "Cannot create the VBR client: " + e.getMessage());
        }
    };

    public void setVbrFactory(VbrFactory f) {
        this.vbrFactory = f;
    }

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private static ServerApiException invalid(String message) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, message);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(access.callerUserId(), org.apache.cloudstack.context.CallContext.current().getCallingAccount().getId(),
                    EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private String userName(Long userId) {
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

    private String domainName(long domainId) {
        DomainVO d = domainDao.findById(domainId);
        return d == null ? null : d.getName();
    }

    private String domainUuid(long domainId) {
        DomainVO d = domainDao.findById(domainId);
        return d == null ? null : d.getUuid();
    }

    private Source source(String uuid) {
        Source s = uuid == null ? null : store.findSourceByUuid(uuid);
        if (s == null) {
            throw invalid("Unknown source " + uuid);
        }
        return s;
    }

    private Lab lab(String uuid) {
        Lab l = uuid == null ? null : store.findLabByUuid(uuid);
        if (l == null) {
            throw invalid("Unknown lab " + uuid);
        }
        return l;
    }

    private Job job(String uuid) {
        Job j = uuid == null ? null : store.findJobByUuid(uuid);
        if (j == null) {
            throw invalid("Unknown verification job " + uuid);
        }
        return j;
    }

    private Run run(String uuid) {
        Run r = uuid == null ? null : store.findRunByUuid(uuid);
        if (r == null) {
            throw invalid("Unknown run " + uuid);
        }
        return r;
    }

    private static String trimmed(String s) {
        return StringUtils.trimToNull(s);
    }

    private static int bounded(Integer v, int dflt, int min, int max, String what) {
        int x = v == null ? dflt : v;
        if (x < min || x > max) {
            throw invalid(what + " must be between " + min + " and " + max);
        }
        return x;
    }

    // ---------------------------------------------------------------- sources (1-6)

    private RecoveryLabSourceResponse toResponse(Source s) {
        RecoveryLabSourceResponse r = new RecoveryLabSourceResponse();
        r.setId(s.uuid);
        r.setName(s.name);
        r.setKind(s.kind);
        r.setUrl(s.url);
        r.setUsername(s.username);
        r.setHasPassword(s.passwordEnc != null);
        r.setPveExtensionId(s.pveExtId);
        r.setVspc(s.vspc);
        r.setMaxConcurrentRestores(s.maxConcurrentRestores);
        r.setCcSite(s.ccSite);
        r.setCopyMethod(s.copyMethod);
        r.setCopyRefreshed(date(s.copyRefreshed));
        r.setReadiness(s.readiness);
        r.setReadinessDetail(s.readinessDetail);
        r.setLastTested(date(s.lastTested));
        r.setCreated(date(s.created));
        return r;
    }

    @Override
    public List<RecoveryLabSourceResponse> listSources(String id) {
        access.requireRootAdmin();
        List<RecoveryLabSourceResponse> out = new ArrayList<>();
        for (Source s : store.listSources()) {
            if (id == null || id.equals(s.uuid)) {
                out.add(toResponse(s));
            }
        }
        return out;
    }

    private static String cleanUrl(String url) {
        String u = trimmed(url);
        if (u == null || !(u.startsWith("https://") || u.startsWith("http://"))) {
            throw invalid("url must start with https:// or http://");
        }
        return u.replaceAll("/+$", "");
    }

    @Override
    public RecoveryLabSourceResponse addSource(SourceParams p) {
        access.requireRootAdmin();
        if (trimmed(p.name) == null || trimmed(p.username) == null || StringUtils.isEmpty(p.password)) {
            throw invalid("name, username and password are required");
        }
        Source s = new Source();
        s.name = p.name.trim();
        try {
            s.kind = SourceKind.parse(p.kind).db();
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
        s.url = cleanUrl(p.url);
        s.username = p.username.trim();
        s.passwordEnc = DBEncryptionUtil.encrypt(p.password);
        s.pveExtId = trimmed(p.pveExtensionId) != null ? p.pveExtensionId.trim() : Versions.pluginIdOf(VbrRestClient.PROXMOX_PLUGIN);
        s.vspc = Boolean.TRUE.equals(p.vspc);
        s.maxConcurrentRestores = bounded(p.maxConcurrentRestores, 2, 1, 4, "maxconcurrentrestores");
        s.ccSite = trimmed(p.ccSite);
        s.copyMethod = trimmed(p.copyMethod);
        store.insertSource(s);
        history.record("source", s.uuid, "CREATED", "Source " + s.name + " added (" + s.kind + ")", access.callerUserId());
        event("RECOVERYLABS.SOURCE.ADD", "Recovery Labs source " + s.name + " added");
        return toResponse(s);
    }

    @Override
    public RecoveryLabSourceResponse updateSource(String id, SourceParams p) {
        access.requireRootAdmin();
        Source s = source(id);
        List<String> changed = new ArrayList<>();
        if (trimmed(p.name) != null) {
            s.name = p.name.trim();
            changed.add("name");
        }
        if (p.url != null) {
            s.url = cleanUrl(p.url);
            changed.add("url");
        }
        if (trimmed(p.username) != null) {
            s.username = p.username.trim();
            changed.add("username");
        }
        if (!StringUtils.isEmpty(p.password)) {
            s.passwordEnc = DBEncryptionUtil.encrypt(p.password);
            changed.add("password");
        }
        if (trimmed(p.pveExtensionId) != null) {
            s.pveExtId = p.pveExtensionId.trim();
            changed.add("pveextensionid");
        }
        if (p.vspc != null) {
            s.vspc = p.vspc;
            changed.add("vspc");
        }
        if (p.maxConcurrentRestores != null) {
            s.maxConcurrentRestores = bounded(p.maxConcurrentRestores, 2, 1, 4, "maxconcurrentrestores");
            changed.add("maxconcurrentrestores");
        }
        if (p.ccSite != null) {
            s.ccSite = trimmed(p.ccSite);
            changed.add("ccsite");
        }
        if (p.copyMethod != null) {
            s.copyMethod = trimmed(p.copyMethod);
            changed.add("copymethod");
        }
        if (changed.contains("url") || changed.contains("username") || changed.contains("password")) {
            s.readiness = "Unknown";
            s.readinessDetail = "Changed since the last test";
        }
        store.saveSource(s);
        history.record("source", s.uuid, "UPDATED", "Changed " + String.join(", ", changed), access.callerUserId());
        return toResponse(s);
    }

    @Override
    public void deleteSource(String id) {
        access.requireRootAdmin();
        Source s = source(id);
        if (store.sourceInUse(s.id)) {
            throw refuse("A verification job still uses this source");
        }
        store.deleteSource(s.id);
        history.record("source", s.uuid, "DELETED", "Source " + s.name + " deleted", access.callerUserId());
        event("RECOVERYLABS.SOURCE.DELETE", "Recovery Labs source " + s.name + " deleted");
    }

    @Override
    public RecoveryLabSourceResponse testSource(String id) {
        access.requireRootAdmin();
        Source s = source(id);
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        try {
            VbrRestClient c = vbrFactory.open(s, s.passwordEnc == null ? null : DBEncryptionUtil.decrypt(s.passwordEnc));
            JsonNode info = c.serverInfo();
            String build = info.path("buildVersion").asText(null);
            notes.add("VBR " + build);
            if (!Versions.atLeast(build, 13, 1)) {
                problems.add("VBR " + build + " is older than 13.1");
            }
            List<Integer> codes = c.restoreOptionCodes();
            List<String> missing = new ArrayList<>();
            for (int code : REQUIRED_RESTORE_CODES) {
                if (!codes.contains(code)) {
                    missing.add(String.valueOf(code));
                }
            }
            if (!missing.isEmpty()) {
                problems.add("The account may not use restore operation " + String.join(", ", missing)
                        + " (entire VM restore to Proxmox, Instant Recovery to Proxmox): give it the Restore Operator role");
            }
            try {
                JsonNode clusters = c.listProxmoxClusters();
                notes.add("Veeam Proxmox plug-in present, " + clusters.size() + " cluster(s)");
                if (s.pveExtId == null) {
                    s.pveExtId = Versions.pluginIdOf(VbrRestClient.PROXMOX_PLUGIN);
                }
            } catch (RuntimeException e) {
                problems.add("The Veeam Proxmox plug-in did not answer: " + e.getMessage());
            }
            if (SourceKind.CC_RECOVERY.db().equals(s.kind)) {
                notes.add("Cloud Connect repository copy not checked yet (phase 1b)");
            }
        } catch (RuntimeException e) {
            problems.add("Login or API call failed: " + Redact.text(e.getMessage()));
        }
        String before = s.readiness;
        s.readiness = problems.isEmpty() ? "Ready" : "Not ready";
        s.readinessDetail = StringUtils.abbreviate(String.join("; ", problems.isEmpty() ? notes : problems), 1000);
        s.lastTested = Instant.now();
        store.saveSource(s);
        history.record("source", s.uuid, "TESTED", s.readiness + ": " + s.readinessDetail + (before.equals(s.readiness) ? "" : " (was " + before + ")"),
                access.callerUserId());
        return toResponse(s);
    }

    @Override
    public List<RecoveryLabBackupObjectResponse> listBackupObjects(String sourceId, String keyword) {
        access.requireRootAdmin();
        Source s = source(sourceId);
        VbrRestClient c = vbrFactory.open(s, s.passwordEnc == null ? null : DBEncryptionUtil.decrypt(s.passwordEnc));
        List<VbrRestClient.BackupObject> objects;
        Map<String, String> backupToJob = new HashMap<>();
        try {
            objects = c.listBackupObjects();
            backupToJob = c.listBackupJobIds();
        } catch (RuntimeException e) {
            throw refuse("The VBR could not be read: " + Redact.text(e.getMessage()));
        }
        Map<String, String> companyOfJob = new HashMap<>();
        Map<String, String> companyNames = new HashMap<>();
        VspcClient vspc = null;
        if (s.vspc && StringUtils.isNotBlank(RlConfig.VspcUrl.value()) && StringUtils.isNotBlank(RlConfig.VspcApiSecret.value())) {
            try {
                vspc = new VspcClient(RlConfig.VspcUrl.value(), RlConfig.VspcApiSecret.value(), Boolean.TRUE.equals(RlConfig.VbrValidateSsl.value()), 30);
                companyNames = vspc.companies();
            } catch (java.security.GeneralSecurityException | RuntimeException e) {
                LOG.warn("VSPC lookup is not available: {}", Redact.text(e.getMessage()));
                vspc = null;
            }
        }
        Map<String, DomainVO> byName = new HashMap<>();
        for (DomainVO d : domainDao.listAll()) {
            byName.put(normalise(d.getName()), d);
        }
        List<RecoveryLabBackupObjectResponse> out = new ArrayList<>();
        String kw = keyword == null ? null : keyword.toLowerCase(Locale.ROOT);
        for (VbrRestClient.BackupObject o : objects) {
            if (kw != null && !(StringUtils.defaultString(o.name).toLowerCase(Locale.ROOT).contains(kw)
                    || StringUtils.defaultString(o.platformName).toLowerCase(Locale.ROOT).contains(kw))) {
                continue;
            }
            RecoveryLabBackupObjectResponse r = new RecoveryLabBackupObjectResponse();
            r.setId(o.id);
            r.setObjectId(o.objectId);
            r.setName(o.name);
            r.setPlatform(o.platformName);
            r.setRestorePointsCount(o.restorePointsCount);
            r.setBackupId(o.backupId);
            String jobId = backupToJob.get(o.backupId);
            if (vspc != null && jobId != null) {
                try {
                    String uid = companyOfJob.containsKey(jobId) ? companyOfJob.get(jobId) : vspc.jobCompany(jobId);
                    companyOfJob.put(jobId, uid);
                    String company = StringUtils.isBlank(uid) ? null : companyNames.get(uid);
                    r.setVspcCompany(company);
                    DomainVO d = company == null ? null : byName.get(normalise(company));
                    if (d != null) {
                        r.setSuggestedDomainId(d.getUuid());
                        r.setSuggestedDomain(d.getName());
                        r.setHaloClientId(singleHaloClient(d.getId()));
                    }
                } catch (RuntimeException e) {
                    LOG.debug("VSPC company of job {} unreadable: {}", jobId, e.getMessage());
                }
            }
            out.add(r);
        }
        return out;
    }

    private static String normalise(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private Long singleHaloClient(long domainId) {
        if (mapping == null) {
            return null;
        }
        try {
            Set<Long> clients = mapping.clientsForDomain(domainId, Instant.now());
            return clients.size() == 1 ? clients.iterator().next() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- labs (7-10)

    private RecoveryLabResponse toResponse(Lab l) {
        RecoveryLabResponse r = new RecoveryLabResponse();
        r.setId(l.uuid);
        r.setName(l.name);
        if (l.targetId != null) {
            r.setTargetId(String.valueOf(l.targetId));
            TargetRef t = services.catalog().find(l.targetId);
            r.setTargetName(t == null ? null : t.name);
        }
        r.setNetworkTemplate(l.networkTemplate);
        r.setMaxVms(l.maxVms);
        r.setMaxVcpu(l.maxVcpu);
        r.setMaxRamGb(l.maxRamGb);
        r.setMaxDiskGb(l.maxDiskGb);
        r.setMaxConcurrentRuns(l.maxConcurrentRuns);
        r.setNodeAffinity(l.nodeAffinity);
        r.setVerifier(l.verifier);
        r.setCreated(date(l.created));
        return r;
    }

    @Override
    public List<RecoveryLabResponse> listLabs(String id) {
        access.requireRootAdmin();
        List<RecoveryLabResponse> out = new ArrayList<>();
        for (Lab l : store.listLabs()) {
            if (id == null || id.equals(l.uuid)) {
                out.add(toResponse(l));
            }
        }
        return out;
    }

    private void applyLab(Lab l, LabParams p) {
        if (trimmed(p.name) != null) {
            l.name = p.name.trim();
        }
        if (p.targetId != null) {
            try {
                l.targetId = p.targetId.isEmpty() ? null : Long.parseLong(p.targetId.trim());
            } catch (NumberFormatException e) {
                throw invalid("targetid must be a target id");
            }
            if (l.targetId != null && !(services.catalog().list().isEmpty()) && services.catalog().find(l.targetId) == null) {
                throw invalid("Unknown target " + l.targetId);
            }
        }
        if (p.networkTemplate != null) {
            if (!"isolated".equals(p.networkTemplate)) {
                throw invalid("networktemplate: only isolated is built in this release");
            }
            l.networkTemplate = p.networkTemplate;
        }
        l.maxVms = bounded(p.maxVms, l.maxVms, 1, 100, "maxvms");
        l.maxVcpu = bounded(p.maxVcpu, l.maxVcpu, 1, 1024, "maxvcpu");
        l.maxRamGb = bounded(p.maxRamGb, l.maxRamGb, 1, 8192, "maxramgb");
        l.maxDiskGb = bounded(p.maxDiskGb, l.maxDiskGb, 1, 1000000, "maxdiskgb");
        l.maxConcurrentRuns = bounded(p.maxConcurrentRuns, l.maxConcurrentRuns, 1, 8, "maxconcurrentruns");
        if (p.nodeAffinity != null) {
            l.nodeAffinity = trimmed(p.nodeAffinity);
        }
        if (p.verifier != null) {
            if (!p.verifier.isEmpty()) {
                try {
                    MAPPER.readTree(p.verifier);
                } catch (java.io.IOException e) {
                    throw invalid("verifier is not valid JSON");
                }
            }
            l.verifier = trimmed(p.verifier);
        }
    }

    @Override
    public RecoveryLabResponse createLab(LabParams p) {
        access.requireRootAdmin();
        if (trimmed(p.name) == null) {
            throw invalid("name is required");
        }
        Lab l = new Lab();
        applyLab(l, p);
        store.insertLab(l);
        history.record("lab", l.uuid, "CREATED", "Lab " + l.name + " created", access.callerUserId());
        event("RECOVERYLABS.LAB.CREATE", "Recovery Labs lab " + l.name + " created");
        return toResponse(l);
    }

    @Override
    public RecoveryLabResponse updateLab(String id, LabParams p) {
        access.requireRootAdmin();
        Lab l = lab(id);
        applyLab(l, p);
        store.saveLab(l);
        history.record("lab", l.uuid, "UPDATED", "Lab " + l.name + " changed", access.callerUserId());
        return toResponse(l);
    }

    @Override
    public void deleteLab(String id) {
        access.requireRootAdmin();
        Lab l = lab(id);
        if (store.labInUse(l.id)) {
            throw refuse("A verification job still uses this lab");
        }
        store.deleteLab(l.id);
        history.record("lab", l.uuid, "DELETED", "Lab " + l.name + " deleted", access.callerUserId());
    }

    // ---------------------------------------------------------------- jobs (11-14)

    private RecoveryLabJobResponse toResponse(Job j) {
        RecoveryLabJobResponse r = new RecoveryLabJobResponse();
        r.setId(j.uuid);
        r.setName(j.name);
        r.setDomainId(domainUuid(j.domainId));
        r.setDomain(domainName(j.domainId));
        r.setHaloClientId(j.haloClientId);
        Source s = store.findSource(j.sourceId);
        Lab l = store.findLab(j.labId);
        r.setSourceId(s == null ? null : s.uuid);
        r.setSourceName(s == null ? null : s.name);
        r.setLabId(l == null ? null : l.uuid);
        r.setLabName(l == null ? null : l.name);
        r.setRestorePointPolicy(j.restorePointPolicy);
        r.setMaxRpAgeHours(j.maxRpAgeHours);
        r.setFailurePolicy(j.failurePolicy);
        r.setHaloNotes(j.haloNotes);
        r.setRetentionDays(j.retentionDays);
        r.setState(j.state);
        r.setCreated(date(j.created));
        List<JobVm> vms = store.jobVms(j.id);
        r.setVmCount(vms.size());
        r.setVms(vmsJson(vms));
        List<Run> last = store.listRuns(j.id, null, 1);
        if (!last.isEmpty()) {
            r.setLastResult(last.get(0).result);
            r.setLastStatus(last.get(0).status);
            r.setLastRun(date(last.get(0).queued));
        }
        return r;
    }

    static String vmsJson(List<JobVm> vms) {
        ArrayNode arr = MAPPER.createArrayNode();
        for (JobVm v : vms) {
            ObjectNode o = arr.addObject();
            o.put("name", v.name);
            o.put("backupobjectref", v.backupObjectRef);
            o.put("bootgroup", v.bootGroup);
            o.put("required", v.required);
            o.put("noagent", v.noAgent);
            putRaw(o, "testip", v.testIp);
            if (v.bootTimeoutMin != null) {
                o.put("boottimeout", v.bootTimeoutMin);
            }
            putJson(o, "hwprofile", v.hwProfile);
            putJson(o, "checks", v.checks);
            putJson(o, "evidence", v.evidence);
        }
        return arr.toString();
    }

    private static void putRaw(ObjectNode o, String k, String v) {
        if (v != null) {
            o.put(k, v);
        }
    }

    private static void putJson(ObjectNode o, String k, String json) {
        if (StringUtils.isBlank(json)) {
            return;
        }
        try {
            o.set(k, MAPPER.readTree(json));
        } catch (java.io.IOException e) {
            o.put(k, json);
        }
    }

    @Override
    public List<RecoveryLabJobResponse> listJobs(String id, Long domainId) {
        List<RecoveryLabJobResponse> out = new ArrayList<>();
        for (Job j : store.listJobs()) {
            if ((id != null && !id.equals(j.uuid)) || (domainId != null && domainId != j.domainId) || !access.mayRead(j.domainId)) {
                continue;
            }
            out.add(toResponse(j));
        }
        return out;
    }

    private static final java.util.regex.Pattern POLICY = java.util.regex.Pattern.compile("latest|latest_older_than:\\d{1,5}");

    private static void checkJobFields(JobParams p, Job j) {
        if (p.restorePointPolicy != null) {
            if (!POLICY.matcher(p.restorePointPolicy).matches()) {
                throw invalid("restorepointpolicy must be latest or latest_older_than:<hours> (a fixed restore point is chosen per run)");
            }
            j.restorePointPolicy = p.restorePointPolicy;
        }
        if (p.failurePolicy != null) {
            if (!"continue".equals(p.failurePolicy) && !"stop_dependents".equals(p.failurePolicy)) {
                throw invalid("failurepolicy must be continue or stop_dependents");
            }
            j.failurePolicy = p.failurePolicy;
        }
        if (p.haloNotes != null) {
            if (!"off".equals(p.haloNotes) && !"on_failure".equals(p.haloNotes) && !"always".equals(p.haloNotes)) {
                throw invalid("halonotes must be off, on_failure or always");
            }
            j.haloNotes = p.haloNotes;
        }
        if (p.state != null) {
            if (!"Enabled".equalsIgnoreCase(p.state) && !"Disabled".equalsIgnoreCase(p.state)) {
                throw invalid("state must be Enabled or Disabled");
            }
            j.state = "Enabled".equalsIgnoreCase(p.state) ? "Enabled" : "Disabled";
        }
        j.maxRpAgeHours = bounded(p.maxRpAgeHours, j.maxRpAgeHours, 1, 24 * 400, "maxrpagehours");
        if (p.retentionDays != null) {
            j.retentionDays = bounded(p.retentionDays, 90, 1, 3650, "retentiondays");
        }
    }

    private List<JobVm> parseVms(String json, Lab lab) {
        List<JobVm> vms;
        try {
            vms = JobSpecs.parseVms(json);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
        if (lab != null && vms.size() > lab.maxVms) {
            throw invalid("The lab allows at most " + lab.maxVms + " VMs per run, the job has " + vms.size());
        }
        return vms;
    }

    @Override
    public RecoveryLabJobResponse createJob(JobParams p) {
        access.requireRootAdmin();
        if (trimmed(p.name) == null) {
            throw invalid("name is required");
        }
        if (p.domainId == null || domainDao.findById(p.domainId) == null) {
            throw invalid("Unknown domain");
        }
        Source s = source(p.sourceId);
        Lab l = lab(p.labId);
        Job j = new Job();
        j.name = p.name.trim();
        j.domainId = p.domainId;
        j.sourceId = s.id;
        j.labId = l.id;
        j.haloClientId = p.haloClientId != null ? p.haloClientId : singleHaloClient(p.domainId);
        checkJobFields(p, j);
        if (StringUtils.isBlank(p.vms)) {
            throw invalid("vms is required");
        }
        List<JobVm> vms = parseVms(p.vms, l);
        store.insertJob(j);
        store.replaceJobVms(j.id, vms);
        history.record("job", j.uuid, "CREATED", "Verification job " + j.name + " created with " + vms.size() + " VM(s)", access.callerUserId());
        event("RECOVERYLABS.JOB.CREATE", "Recovery Labs verification job " + j.name + " created");
        return toResponse(j);
    }

    @Override
    public RecoveryLabJobResponse updateJob(String id, JobParams p) {
        access.requireRootAdmin();
        Job j = job(id);
        if (trimmed(p.name) != null) {
            j.name = p.name.trim();
        }
        Lab l = store.findLab(j.labId);
        if (p.sourceId != null) {
            j.sourceId = source(p.sourceId).id;
        }
        if (p.labId != null) {
            l = lab(p.labId);
            j.labId = l.id;
        }
        if (p.haloClientId != null) {
            j.haloClientId = p.haloClientId;
        }
        checkJobFields(p, j);
        List<JobVm> vms = StringUtils.isBlank(p.vms) ? null : parseVms(p.vms, l);
        store.saveJob(j);
        if (vms != null) {
            store.replaceJobVms(j.id, vms);
        }
        history.record("job", j.uuid, "UPDATED", "Verification job " + j.name + " changed" + (vms == null ? "" : " (VM list replaced, " + vms.size() + " VM(s))"),
                access.callerUserId());
        return toResponse(j);
    }

    @Override
    public void deleteJob(String id) {
        access.requireRootAdmin();
        Job j = job(id);
        if (engines.control().hasActiveRun(j.id)) {
            throw refuse("A run of this job is queued or in progress");
        }
        store.deleteJob(j.id);
        history.record("job", j.uuid, "DELETED", "Verification job " + j.name + " deleted", access.callerUserId());
        event("RECOVERYLABS.JOB.DELETE", "Recovery Labs verification job " + j.name + " deleted");
    }

    // ---------------------------------------------------------------- runs (15-18)

    private RecoveryLabRunResponse toResponse(Run r) {
        RecoveryLabRunResponse x = new RecoveryLabRunResponse();
        x.setId(r.uuid);
        Job j = store.findJob(r.jobId);
        x.setVerificationJobId(j == null ? null : j.uuid);
        x.setVerificationJobName(j == null ? "(deleted job)" : j.name);
        x.setDomainId(domainUuid(r.domainId));
        x.setDomain(domainName(r.domainId));
        x.setHaloClientId(r.haloClientId);
        if (j != null) {
            Lab l = store.findLab(j.labId);
            Source s = store.findSource(j.sourceId);
            x.setLabName(l == null ? null : l.name);
            x.setSourceName(s == null ? null : s.name);
        }
        x.setTrigger(r.trigger);
        x.setStartedBy(userName(r.startedBy));
        x.setPhase(r.phase);
        x.setStatus(r.status);
        x.setResult(r.result);
        x.setVlan(r.vlan);
        x.setQueued(date(r.queued));
        x.setStarted(date(r.started));
        x.setEnded(date(r.ended));
        if (r.started != null) {
            x.setDurationSeconds(Duration.between(r.started, r.ended == null ? Instant.now() : r.ended).getSeconds());
        }
        x.setDryRun(r.dryRun);
        x.setTeardownIncomplete(r.teardownIncomplete);
        x.setQueueReason(r.queueReason);
        x.setMessage(r.message);
        x.setManifestSha256(r.manifestSha256);
        return x;
    }

    @Override
    public List<RecoveryLabRunResponse> listRuns(String id, String jobId, Long domainId) {
        Long jobDbId = null;
        if (jobId != null) {
            Job j = store.findJobByUuid(jobId);
            if (j == null) {
                return new ArrayList<>();
            }
            jobDbId = j.id;
        }
        List<RecoveryLabRunResponse> out = new ArrayList<>();
        for (Run r : store.listRuns(jobDbId, domainId, 1000)) {
            if ((id != null && !id.equals(r.uuid)) || !access.mayRead(r.domainId)) {
                continue;
            }
            out.add(toResponse(r));
        }
        return out;
    }

    @Override
    public RecoveryLabRunResponse startRun(String jobId, Boolean dryRun, String restorePointPolicy) {
        Job j = job(jobId);
        access.requireRun(j.domainId);
        if (restorePointPolicy != null) {
            access.requireRootAdmin();
            if (!restorePointPolicy.matches("latest|latest_older_than:\\d{1,5}|fixed:[A-Za-z0-9-]{8,64}")) {
                throw invalid("restorepointpolicy must be latest, latest_older_than:<hours> or fixed:<restore point id>");
            }
        }
        RunRef ref;
        try {
            ref = engines.control().enqueue(j.id, Trigger.MANUAL, access.callerUserId(), Boolean.TRUE.equals(dryRun), restorePointPolicy);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        event("RECOVERYLABS.RUN.START", "Recovery Labs run queued for job " + j.name);
        return toResponse(store.findRun(ref.id));
    }

    @Override
    public RecoveryLabRunResponse cancelRun(String id) {
        Run r = run(id);
        access.requireRun(r.domainId);
        try {
            engines.control().cancel(r.id, access.callerUserId());
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        event("RECOVERYLABS.RUN.CANCEL", "Recovery Labs run " + r.uuid + " cancel requested");
        return toResponse(store.findRun(r.id));
    }

    @Override
    public List<RecoveryLabRunVmResponse> listRunVms(String runId) {
        Run r = run(runId);
        access.requireRead(r.domainId);
        List<RecoveryLabRunVmResponse> out = new ArrayList<>();
        for (RunVm v : store.runVms(r.id)) {
            RecoveryLabRunVmResponse x = new RecoveryLabRunVmResponse();
            x.setId(v.uuid);
            x.setRunId(r.uuid);
            x.setName(v.name);
            x.setBootGroup(v.bootGroup);
            x.setRequired(v.required);
            x.setRestorePointId(v.rpId);
            x.setRestorePointTime(date(v.rpTime));
            x.setRpoAgeSeconds(v.rpoAgeSec);
            x.setState(v.state);
            x.setChecks(v.checksJson);
            x.setScreenshotId(v.screenshotEvidenceId);
            x.setFileEvidenceIds(v.fileEvidenceIds);
            x.setBootSeconds(v.bootSeconds);
            x.setWarnings(v.warnings);
            x.setError(v.error);
            x.setLabNode(v.labNode);
            x.setLabVmId(v.labVmid);
            out.add(x);
        }
        return out;
    }

    // ---------------------------------------------------------------- history, capacity, orphans (19-22)

    @Override
    public List<RecoveryLabHistoryResponse> listHistory(String resourceType, String resourceId) {
        switch (resourceType == null ? "" : resourceType) {
            case "run":
                access.requireRead(run(resourceId).domainId);
                break;
            case "job":
                access.requireRead(job(resourceId).domainId);
                break;
            default:
                access.requireRootAdmin();
                break;
        }
        List<RecoveryLabHistoryResponse> out = new ArrayList<>();
        for (HistoryRow h : store.listHistory(resourceType, resourceId, 500)) {
            RecoveryLabHistoryResponse x = new RecoveryLabHistoryResponse();
            x.setId(h.uuid);
            x.setResourceType(h.resourceType);
            x.setResourceId(h.resourceUuid);
            x.setEventType(h.eventType);
            x.setDescription(h.description);
            x.setUsername(userName(h.userId));
            x.setCreated(date(h.created));
            out.add(x);
        }
        return out;
    }

    @Override
    public List<RecoveryLabCapacityResponse> listCapacity() {
        access.requireRootAdmin();
        Admission.Reserve reserve = Admission.Reserve.parse(RlConfig.FailoverReserve.value());
        List<Run> active = store.activeRuns();
        List<RecoveryLabCapacityResponse> out = new ArrayList<>();
        for (TargetRef t : services.catalog().list()) {
            RecoveryLabCapacityResponse x = new RecoveryLabCapacityResponse();
            x.setTargetId(String.valueOf(t.id));
            x.setTargetName(t.name);
            x.setKind(t.kind.name().toLowerCase(Locale.ROOT));
            TargetCapacity c = null;
            try {
                c = services.catalog().capacity(t);
            } catch (RuntimeException e) {
                x.setDetail("Capacity unreadable: " + Redact.text(e.getMessage()));
            }
            long reserveMb = reserve.ramGb * 1024;
            x.setFailoverReserveRamMb(reserveMb);
            if (c != null) {
                x.setFreeRamMb(c.freeRamMb);
                x.setRunningLabRamMb(c.runningLabRamMb);
                x.setAvailableRamMb(c.freeRamMb < 0 ? -1 : Math.max(0, c.freeRamMb - c.runningLabRamMb - reserveMb));
                x.setStagingFreeGb(c.stagingFreeGb);
                x.setDetail(c.detail);
            }
            int running = 0;
            int queued = 0;
            for (Run r : active) {
                Job j = store.findJob(r.jobId);
                Lab l = j == null ? null : store.findLab(j.labId);
                if (l != null && l.targetId != null && l.targetId == t.id) {
                    if (Phase.QUEUED.name().equals(r.phase)) {
                        queued++;
                    } else {
                        running++;
                    }
                }
            }
            x.setRunsInProgress(running);
            x.setQueuedRuns(queued);
            x.setMaxConcurrentRuns(t.maxConcurrentRuns);
            out.add(x);
        }
        return out;
    }

    @Override
    public List<RecoveryLabOrphanResponse> listOrphans() {
        access.requireRootAdmin();
        List<RecoveryLabOrphanResponse> out = new ArrayList<>();
        for (OrphanRef o : engines.orphans().list()) {
            RecoveryLabOrphanResponse x = new RecoveryLabOrphanResponse();
            x.setId(o.id);
            x.setKind(o.kind);
            x.setExtRef(o.extRef);
            x.setTarget(o.target);
            x.setReason(o.reason);
            x.setAllMarkers(o.allMarkers);
            x.setAge(date(o.age));
            if (o.runId != null) {
                Run r = store.findRun(o.runId);
                x.setRunId(r == null ? null : r.uuid);
            }
            out.add(x);
        }
        return out;
    }

    @Override
    public boolean purgeOrphan(String id) {
        access.requireRootAdmin();
        try {
            boolean gone = engines.orphans().purge(id, access.callerUserId());
            event("RECOVERYLABS.ORPHAN.PURGE", "Recovery Labs orphan " + id + (gone ? " cleared" : " could not be cleared"));
            return gone;
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
    }

    // ---------------------------------------------------------------- plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListRecoveryLabSourcesCmd.class);
        cmds.add(AddRecoveryLabSourceCmd.class);
        cmds.add(UpdateRecoveryLabSourceCmd.class);
        cmds.add(DeleteRecoveryLabSourceCmd.class);
        cmds.add(TestRecoveryLabSourceCmd.class);
        cmds.add(ListRecoveryLabBackupObjectsCmd.class);
        cmds.add(ListRecoveryLabsCmd.class);
        cmds.add(CreateRecoveryLabCmd.class);
        cmds.add(UpdateRecoveryLabCmd.class);
        cmds.add(DeleteRecoveryLabCmd.class);
        cmds.add(ListRecoveryLabJobsCmd.class);
        cmds.add(CreateRecoveryLabJobCmd.class);
        cmds.add(UpdateRecoveryLabJobCmd.class);
        cmds.add(DeleteRecoveryLabJobCmd.class);
        cmds.add(ListRecoveryLabRunsCmd.class);
        cmds.add(StartRecoveryLabRunCmd.class);
        cmds.add(CancelRecoveryLabRunCmd.class);
        cmds.add(ListRecoveryLabRunVmsCmd.class);
        cmds.add(ListRecoveryLabHistoryCmd.class);
        cmds.add(ListRecoveryLabCapacityCmd.class);
        cmds.add(ListRecoveryLabOrphansCmd.class);
        cmds.add(PurgeRecoveryLabOrphanCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return RecoveryLabService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return RlConfig.all();
    }
}
