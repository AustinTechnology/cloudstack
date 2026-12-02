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
package org.apache.cloudstack.recoverylabs.restore;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.recoverylabs.core.Redact;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.recoverylabs.restore.api.command.AddRecoveryLabTargetCmd;
import org.apache.cloudstack.recoverylabs.restore.api.command.DeleteRecoveryLabTargetCmd;
import org.apache.cloudstack.recoverylabs.restore.api.command.ListRecoveryLabRestorePointsCmd;
import org.apache.cloudstack.recoverylabs.restore.api.command.ListRecoveryLabTargetsCmd;
import org.apache.cloudstack.recoverylabs.restore.api.command.TestRecoveryLabTargetCmd;
import org.apache.cloudstack.recoverylabs.restore.api.command.UpdateRecoveryLabTargetCmd;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabRestorePointResponse;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabTargetResponse;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.dc.ClusterVO;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The restore lane's API (DESIGN 12.1 commands 23-28): targets, their test and the restore points of a backup object. Admin only, as core's source commands
 * are: {@code authorized = {Admin}} on the command and {@code requireRootAdmin} here. Failures reach the caller as {@link ServerApiException}, because a plain
 * runtime exception is shown as "Internal error executing command". The token secret is encrypted before it is stored and is never returned or logged.
 */
public class RestoreManagerImpl extends ManagerBase implements RecoveryLabRestoreService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(RestoreManagerImpl.class);
    private static final Pattern WORD = Pattern.compile("^[A-Za-z0-9_.+-]{1,64}$");
    private static final Pattern TOKEN_ID = Pattern.compile("^[^\\s@!]+@[A-Za-z0-9_.-]+![A-Za-z0-9_.-]+$");

    @Inject
    private TargetStore store;
    @Inject
    private SecretCodec codec;
    @Inject
    private RlAccess access;
    @Inject
    private HistoryService history;
    @Inject
    private TargetCatalogImpl catalog;
    @Inject
    private TargetTester tester;
    @Inject
    private SourceDirectory sources;
    @Inject
    private VeeamFactory veeams;
    @Inject
    private RestoreSettings settings;
    @Inject
    private ClusterDao clusterDao;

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

    private static String trimmed(String s) {
        return StringUtils.trimToNull(s);
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(access.callerUserId(), org.apache.cloudstack.context.CallContext.current().getCallingAccount().getId(),
                    EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private TargetRow target(String id) {
        TargetRow t = null;
        if (id != null) {
            t = store.findByUuid(id);
            if (t == null && id.matches("\\d+")) {
                t = store.find(Long.parseLong(id));
            }
        }
        if (t == null) {
            throw invalid("Unknown target " + id);
        }
        return t;
    }

    private static String word(String what, String v) {
        String s = trimmed(v);
        if (s == null || !WORD.matcher(s).matches()) {
            throw invalid(what + " must be 1 to 64 letters, digits or _ . + -");
        }
        return s;
    }

    private static String cleanUrl(String url) {
        String u = trimmed(url);
        if (u == null || !(u.startsWith("https://") || u.startsWith("http://"))) {
            throw invalid("pveapi must start with https:// or http://");
        }
        return u.replaceAll("/+$", "");
    }

    private static String tokenId(String v) {
        String s = trimmed(v);
        if (s == null || !TOKEN_ID.matcher(s).matches()) {
            throw invalid("tokenid must look like user@realm!tokenname");
        }
        return s;
    }

    private static void range(int min, int max) {
        if (min < 100 || max > 999999999 || min > max || max - min > 100000) {
            throw invalid("The VMID range must lie between 100 and 999999999, with the first id not above the last and at most 100001 ids");
        }
    }

    private static int bounded(Integer v, int dflt, int min, int max, String what) {
        int x = v == null ? dflt : v;
        if (x < min || x > max) {
            throw invalid(what + " must be between " + min + " and " + max);
        }
        return x;
    }

    private RecoveryLabTargetResponse toResponse(TargetRow t) {
        RecoveryLabTargetResponse r = new RecoveryLabTargetResponse();
        r.setId(t.uuid);
        r.setTargetId(String.valueOf(t.id));
        r.setName(t.name);
        r.setKind(t.kind);
        if (t.clusterId != null) {
            ClusterVO c = clusterDao.findById(t.clusterId);
            r.setClusterId(c == null ? null : c.getUuid());
            r.setClusterName(c == null ? null : c.getName());
        }
        r.setPveApi(t.pveApi);
        r.setTokenId(t.tokenId);
        r.setHasTokenSecret(t.tokenSecretEnc != null);
        r.setValidateSsl(t.validateSsl);
        r.setPool(t.pool);
        r.setVmidMin(t.vmidMin);
        r.setVmidMax(t.vmidMax);
        r.setTag(t.tag);
        r.setBridge(t.bridge);
        r.setStagingStorage(t.stagingStorage);
        r.setRestoreStorage(t.restoreStorage);
        r.setVerifierTemplate(t.verifierTemplate);
        r.setWorkerId(t.workerId == null ? null : store.workerUuid(t.workerId));
        r.setMaxConcurrentRuns(t.maxConcurrentRuns);
        r.setDriver(settings.labCloneEnabled() ? LabClone.KEY : settings.driverKey());
        r.setReadiness(t.readiness);
        r.setReadinessDetail(t.readinessDetail);
        r.setLastTested(date(t.lastTested));
        r.setCreated(date(t.created));
        return r;
    }

    private Long cluster(String uuid) {
        if (trimmed(uuid) == null) {
            return null;
        }
        ClusterVO c = clusterDao.findByUuid(uuid.trim());
        if (c == null) {
            throw invalid("Unknown cluster " + uuid);
        }
        return c.getId();
    }

    // ---------------------------------------------------------------- targets (23-27)

    @Override
    public List<RecoveryLabTargetResponse> listTargets(String id) {
        access.requireRootAdmin();
        List<RecoveryLabTargetResponse> out = new ArrayList<>();
        for (TargetRow t : store.list()) {
            if (id == null || id.equals(t.uuid) || id.equals(String.valueOf(t.id))) {
                out.add(toResponse(t));
            }
        }
        return out;
    }

    @Override
    public RecoveryLabTargetResponse addTarget(TargetParams p) {
        access.requireRootAdmin();
        if (trimmed(p.name) == null) {
            throw invalid("name is required");
        }
        TargetRow t = new TargetRow();
        t.name = p.name.trim();
        String kind = p.kind == null ? "proxmox" : p.kind.trim().toLowerCase(Locale.ROOT);
        if (!kind.equals("proxmox") && !kind.equals("kvm")) {
            throw invalid("kind must be proxmox or kvm");
        }
        t.kind = kind;
        t.clusterId = cluster(p.clusterId);
        if (kind.equals("proxmox")) {
            t.pveApi = cleanUrl(p.pveApi);
            t.tokenId = tokenId(p.tokenId);
            if (StringUtils.isEmpty(p.tokenSecret)) {
                throw invalid("tokensecret is required for a Proxmox target");
            }
            t.tokenSecretEnc = codec.encrypt(p.tokenSecret);
        }
        t.validateSsl = Boolean.TRUE.equals(p.validateSsl);
        apply(t, p, true);
        store.insert(t);
        history.record("target", t.uuid, "CREATED", "Target " + t.name + " added (" + t.kind + ")", access.callerUserId());
        event("RECOVERYLABS.TARGET.ADD", "Recovery Labs target " + t.name + " added");
        return toResponse(t);
    }

    /** Settings shared by add and update. */
    private void apply(TargetRow t, TargetParams p, boolean adding) {
        if (adding || p.pool != null) {
            t.pool = word("pool", adding && p.pool == null ? t.pool : p.pool);
        }
        if (adding || p.tag != null) {
            t.tag = word("tag", adding && p.tag == null ? t.tag : p.tag);
        }
        if (adding || p.bridge != null) {
            t.bridge = word("bridge", adding && p.bridge == null ? t.bridge : p.bridge);
        }
        if (adding || p.stagingStorage != null) {
            t.stagingStorage = adding && p.stagingStorage == null ? t.stagingStorage : trimmed(p.stagingStorage) == null ? null : word("stagingstorage", p.stagingStorage);
        }
        if (p.restoreStorage != null) {
            t.restoreStorage = trimmed(p.restoreStorage) == null ? null : word("restorestorage", p.restoreStorage);
        }
        if (p.verifierTemplate != null) {
            String v = trimmed(p.verifierTemplate);
            if (v != null && !v.matches("\\d{1,9}")) {
                throw invalid("verifiertemplate must be a VMID");
            }
            t.verifierTemplate = v;
        }
        if (p.workerId != null) {
            String w = trimmed(p.workerId);
            if (w == null) {
                t.workerId = null;
            } else {
                Long wid = store.workerIdByUuid(w);
                if (wid == null) {
                    throw invalid("workerid " + w + " is not a lab worker (use the id listRecoveryLabWorkers returns)");
                }
                t.workerId = wid;
            }
        }
        int min = p.vmidMin != null ? p.vmidMin : t.vmidMin;
        int max = p.vmidMax != null ? p.vmidMax : t.vmidMax;
        range(min, max);
        t.vmidMin = min;
        t.vmidMax = max;
        if (adding || p.maxConcurrentRuns != null) {
            t.maxConcurrentRuns = bounded(p.maxConcurrentRuns, adding ? 2 : t.maxConcurrentRuns, 1, 10, "maxconcurrentruns");
        }
    }

    @Override
    public RecoveryLabTargetResponse updateTarget(String id, TargetParams p) {
        access.requireRootAdmin();
        TargetRow t = target(id);
        List<String> changed = new ArrayList<>();
        if (trimmed(p.name) != null) {
            t.name = p.name.trim();
            changed.add("name");
        }
        if (p.clusterId != null) {
            t.clusterId = cluster(p.clusterId);
            changed.add("clusterid");
        }
        boolean connection = false;
        if (p.pveApi != null) {
            t.pveApi = cleanUrl(p.pveApi);
            changed.add("pveapi");
            connection = true;
        }
        if (p.tokenId != null) {
            t.tokenId = tokenId(p.tokenId);
            changed.add("tokenid");
            connection = true;
        }
        if (!StringUtils.isEmpty(p.tokenSecret)) {
            t.tokenSecretEnc = codec.encrypt(p.tokenSecret);
            changed.add("tokensecret");
            connection = true;
        }
        if (p.validateSsl != null) {
            t.validateSsl = p.validateSsl;
            changed.add("validatessl");
            connection = true;
        }
        apply(t, p, false);
        for (String[] f : new String[][] {{"pool", p.pool}, {"vmidmin", p.vmidMin == null ? null : "x"}, {"vmidmax", p.vmidMax == null ? null : "x"}, {"tag", p.tag}, {"bridge", p.bridge},
            {"stagingstorage", p.stagingStorage}, {"restorestorage", p.restoreStorage}, {"verifiertemplate", p.verifierTemplate},
            {"workerid", p.workerId == null ? null : "x"}, {"maxconcurrentruns", p.maxConcurrentRuns == null ? null : "x"}}) {
            if (f[1] != null) {
                changed.add(f[0]);
                connection |= !f[0].equals("maxconcurrentruns") && !f[0].equals("workerid");
            }
        }
        if (connection) {
            t.readiness = "Unknown";
            t.readinessDetail = "Changed since the last test";
        }
        store.save(t);
        history.record("target", t.uuid, "UPDATED", "Changed " + String.join(", ", changed), access.callerUserId());
        return toResponse(t);
    }

    @Override
    public void deleteTarget(String id) {
        access.requireRootAdmin();
        TargetRow t = target(id);
        if (store.inUse(t.id)) {
            throw refuse("A lab still uses this target");
        }
        store.delete(t.id);
        history.record("target", t.uuid, "DELETED", "Target " + t.name + " deleted", access.callerUserId());
        event("RECOVERYLABS.TARGET.DELETE", "Recovery Labs target " + t.name + " deleted");
    }

    @Override
    public RecoveryLabTargetResponse testTarget(String id) {
        access.requireRootAdmin();
        TargetRow t = target(id);
        TargetTester.Result res;
        try {
            res = tester.run(catalog.ref(t));
        } catch (RuntimeException e) {
            res = new TargetTester.Result();
            res.checks.add(new TargetTester.Check("FAIL", "The test could not run: " + Redact.text(e.getMessage())));
        }
        String before = t.readiness;
        t.readiness = res.ready() ? "Ready" : "Not ready";
        t.readinessDetail = StringUtils.abbreviate(res.text(), 4000);
        t.lastTested = Instant.now();
        store.save(t);
        history.record("target", t.uuid, "TESTED", t.readiness + (before.equals(t.readiness) ? "" : " (was " + before + ")") + ": "
                + StringUtils.abbreviate(res.text().replace('\n', ' '), 400), access.callerUserId());
        RecoveryLabTargetResponse r = toResponse(t);
        r.setNodes(String.join(", ", res.nodes));
        return r;
    }

    // ---------------------------------------------------------------- restore points (28)

    @Override
    public List<RecoveryLabRestorePointResponse> listRestorePoints(String sourceId, String backupObjectId) {
        access.requireRootAdmin();
        if (trimmed(backupObjectId) == null) {
            throw invalid("backupobjectid is required");
        }
        SourceRef s = sourceId == null ? null : sources.findByUuid(sourceId);
        if (s == null) {
            throw invalid("Unknown source " + sourceId);
        }
        List<VbrRestClient.RestorePoint> points;
        JsonNode obj;
        try {
            VeeamApi api = veeams.open(s);
            obj = api.backupObject(backupObjectId.trim());
            points = api.restorePoints(backupObjectId.trim());
        } catch (RuntimeException e) {
            throw refuse("The VBR could not be read: " + Redact.text(e.getMessage()));
        }
        points.sort(Comparator.comparing((VbrRestClient.RestorePoint p) -> RestorePolicy.time(p.creationTime), Comparator.nullsFirst(Comparator.<Instant>naturalOrder())).reversed());
        List<RecoveryLabRestorePointResponse> out = new ArrayList<>();
        Instant now = Instant.now();
        for (VbrRestClient.RestorePoint p : points) {
            RecoveryLabRestorePointResponse r = new RecoveryLabRestorePointResponse();
            Instant when = RestorePolicy.time(p.creationTime);
            r.setId(p.id);
            r.setBackupObjectId(backupObjectId.trim());
            r.setBackupObjectName(obj.path("name").asText(null));
            r.setPlatform(obj.path("platformName").asText(null));
            r.setSourceId(s.uuid);
            r.setSourceName(s.name);
            r.setCreationTime(date(when));
            r.setType(p.type);
            r.setAgeHours(when == null ? null : Duration.between(when, now).toHours());
            r.setAllowedOperations(String.join(", ", p.allowedOperations));
            out.add(r);
        }
        return out;
    }

    // ---------------------------------------------------------------- registration

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListRecoveryLabTargetsCmd.class);
        cmds.add(AddRecoveryLabTargetCmd.class);
        cmds.add(UpdateRecoveryLabTargetCmd.class);
        cmds.add(DeleteRecoveryLabTargetCmd.class);
        cmds.add(TestRecoveryLabTargetCmd.class);
        cmds.add(ListRecoveryLabRestorePointsCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return RecoveryLabRestoreService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return RestoreConfig.all();
    }
}
