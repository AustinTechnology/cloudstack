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
package org.apache.cloudstack.recoverylabs.evidence;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.StoreRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.evidence.api.command.AddRecoveryLabWorkerCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.DeleteRecoveryLabWorkerCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.DownloadRecoveryLabEvidenceCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.ListRecoveryLabEvidenceCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.ListRecoveryLabWorkersCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.TestRecoveryLabEvidenceStoreCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.TestRecoveryLabWorkerCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.UpdateRecoveryLabEvidenceStoreCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.command.UpdateRecoveryLabWorkerCmd;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceDownloadResponse;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceResponse;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceStoreResponse;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabWorkerResponse;
import org.apache.cloudstack.recoverylabs.spi.RlValues.StoredRef;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The evidence lane's manager (DESIGN 12.1 commands 36-44): workers, the evidence listing and download, the store settings. Admin-only commands call
 * {@code requireRootAdmin}; evidence reads check that the run's domain is visible to the caller and that Recovery Labs is enabled for it. The daily
 * retention purge runs here, inside {@link ManagedContextRunnable}.
 */
public class EvidenceManagerImpl extends ManagerBase implements EvidenceService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(EvidenceManagerImpl.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    static final long MAX_STREAM = 16L * 1024 * 1024;
    static final Duration PRESIGN_TTL = Duration.ofMinutes(10);

    @Inject
    private EvidenceRepo repo;
    @Inject
    private WorkerRegistry workers;
    @Inject
    private StoreSettings storeSettings;
    @Inject
    private EvidenceStoreImpl evidenceStore;
    @Inject
    private EvidenceSettings settings;
    @Inject
    private RetentionPurger purger;
    @Inject
    private RlAccess access;
    @Inject
    private RlStore store;
    @Inject
    private DomainDao domainDao;
    private ScheduledExecutorService scheduler;

    private static ServerApiException invalid(String message) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, message);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    // ---------------------------------------------------------------- workers

    private RecoveryLabWorkerResponse toResponse(WorkerRow w) {
        RecoveryLabWorkerResponse r = new RecoveryLabWorkerResponse();
        r.setId(w.uuid);
        r.setName(w.name);
        r.setHost(w.host);
        r.setPort(w.port);
        r.setSshUser(w.sshUser);
        r.setPublicKey(w.publicKey);
        r.setInstallLine(w.publicKey == null ? null : WorkerKeys.installLine(w.publicKey, null));
        r.setHasPrivateKey(StringUtils.isNotBlank(w.privateKeyEnc));
        r.setHostKey(w.hostKey);
        r.setHostKeyFingerprint(w.hostKey == null ? null : WorkerKeys.fingerprint(w.hostKey));
        r.setPyzSha256(w.pyzSha256);
        r.setRunningPyzSha256(w.runningPyzSha256);
        r.setState(w.state);
        r.setLastResult(w.lastResult);
        r.setLastTested(date(w.lastTested));
        r.setCapabilities(w.capabilities);
        r.setCreated(date(w.created));
        return r;
    }

    @Override
    public List<RecoveryLabWorkerResponse> listWorkers(String id) {
        access.requireRootAdmin();
        List<RecoveryLabWorkerResponse> out = new ArrayList<>();
        for (WorkerRow w : workers.list()) {
            if (StringUtils.isBlank(id) || id.equals(w.uuid)) {
                out.add(toResponse(w));
            }
        }
        return out;
    }

    @Override
    public RecoveryLabWorkerResponse addWorker(String name, String host, Integer port, String sshUser, String hostKey, String pyzSha256) {
        access.requireRootAdmin();
        try {
            return toResponse(workers.add(name, host, port, sshUser, hostKey, pyzSha256, access.callerUserId()));
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    @Override
    public RecoveryLabWorkerResponse updateWorker(String id, String name, String host, Integer port, String sshUser, String hostKey, String pyzSha256,
            boolean rotateKey) {
        access.requireRootAdmin();
        try {
            return toResponse(workers.update(id, name, host, port, sshUser, hostKey, pyzSha256, rotateKey, access.callerUserId()));
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    @Override
    public void deleteWorker(String id) {
        access.requireRootAdmin();
        try {
            workers.delete(id, access.callerUserId());
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    @Override
    public RecoveryLabWorkerResponse testWorker(String id, boolean pin) {
        access.requireRootAdmin();
        try {
            return toResponse(workers.test(id, pin, access.callerUserId()));
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    // ---------------------------------------------------------------- evidence

    private String[] domainOf(long domainId) {
        Domain d = domainDao.findById(domainId);
        return d == null ? new String[] {String.valueOf(domainId), ""} : new String[] {d.getUuid(), d.getName()};
    }

    private RecoveryLabEvidenceResponse toResponse(EvidenceRow e, Run run, Job job) {
        RecoveryLabEvidenceResponse r = new RecoveryLabEvidenceResponse();
        r.setId(e.uuid);
        r.setRunId(e.runUuid);
        if (job != null) {
            r.setVerificationJobId(job.uuid);
            r.setVerificationJobName(job.name);
        }
        String[] d = domainOf(e.domainId);
        r.setDomainId(d[0]);
        r.setDomain(d[1]);
        r.setVmName(e.vmName);
        r.setKind(e.kind);
        r.setName(e.name);
        r.setSha256(e.sha256);
        r.setSize(e.size);
        r.setContentType(e.contentType);
        r.setMethod(e.method);
        r.setMeta(e.meta);
        r.setCaptured(date(e.captured));
        r.setPurged(date(e.purged));
        // the bucket key names the domain uuid and is an operator's detail: customers see the artefact, not where it lives
        r.setObjectKey(access.isRootAdmin() ? e.objectKey : null);
        if (StringUtils.isNotBlank(e.meta)) {
            try {
                JsonNode m = JSON.readTree(e.meta);
                r.setPath(text(m, "path"));
                r.setFileSha256(text(m, "sha256"));
                r.setSource(text(m, "source"));
                if (m.has("size") && StringUtils.isNumeric(m.get("size").asText())) {
                    r.setFileSize(Long.parseLong(m.get("size").asText()));
                }
                if (m.has("blank")) {
                    r.setBlank(Boolean.parseBoolean(m.get("blank").asText()));
                }
            } catch (IOException ignored) {
                // a row whose meta is not JSON still lists; it just has no extra columns
            }
        }
        return r;
    }

    private static String text(JsonNode n, String k) {
        return n.has(k) && !n.get(k).isNull() ? n.get(k).asText() : null;
    }

    @Override
    public List<RecoveryLabEvidenceResponse> listEvidence(String runId, String id, String vmName) {
        List<EvidenceRow> rows = new ArrayList<>();
        Run run = null;
        if (StringUtils.isNotBlank(id)) {
            EvidenceRow e = repo.findEvidenceByUuid(id);
            if (e == null) {
                throw invalid("Unknown evidence " + id);
            }
            access.requireRead(e.domainId);
            rows.add(e);
            run = e.runId == null ? null : store.findRun(e.runId);
        } else if (StringUtils.isNotBlank(runId)) {
            run = store.findRunByUuid(runId);
            if (run == null) {
                throw invalid("Unknown run " + runId);
            }
            access.requireRead(run.domainId);
            rows.addAll(repo.listEvidenceOfRun(run.uuid, StringUtils.trimToNull(vmName)));
        } else {
            throw invalid("Give runid or id");
        }
        Job job = run == null ? null : store.findJob(run.jobId);
        List<RecoveryLabEvidenceResponse> out = new ArrayList<>();
        for (EvidenceRow e : rows) {
            out.add(toResponse(e, run, job));
        }
        return out;
    }

    @Override
    public RecoveryLabEvidenceDownloadResponse downloadEvidence(String id) {
        EvidenceRow e = repo.findEvidenceByUuid(id);
        if (e == null) {
            throw invalid("Unknown evidence " + id);
        }
        access.requireRead(e.domainId);
        if (e.purged != null) {
            throw refuse("This evidence was purged at the end of its retention. Its hash is kept: " + e.sha256);
        }
        RecoveryLabEvidenceDownloadResponse r = new RecoveryLabEvidenceDownloadResponse();
        r.setId(e.uuid);
        r.setName(e.name);
        r.setContentType(e.contentType);
        r.setSize(e.size);
        r.setSha256(e.sha256);
        try {
            StoredRef ref = new StoredRef();
            ref.id = e.uuid;
            ref.key = e.objectKey;
            java.net.URI url = evidenceStore.downloadUrl(ref, PRESIGN_TTL);
            if (url != null) {
                r.setDelivery("presigned");
                r.setUrl(url.toString());
                return r;
            }
            if (e.size > MAX_STREAM) {
                throw refuse("This object is larger than 16 MiB and the bucket has no public endpoint for a presigned download");
            }
            r.setDelivery("streamed");
            r.setContent(Base64.getEncoder().encodeToString(evidenceStore.readVerified(e)));
            return r;
        } catch (EvidenceStoreImpl.IntegrityException ex) {
            LOG.error("Evidence integrity failure for {}: {}", e.uuid, ex.getMessage());
            throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, ex.getMessage());
        } catch (RuntimeException ex) {
            if (ex instanceof ServerApiException) {
                throw ex;
            }
            throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, ex.getMessage());
        }
    }

    // ---------------------------------------------------------------- store

    private RecoveryLabEvidenceStoreResponse toResponse(StoreRow s) {
        RecoveryLabEvidenceStoreResponse r = new RecoveryLabEvidenceStoreResponse();
        r.setBucket(settings.bucket());
        if (s == null) {
            r.setConfigured(false);
            r.setHasAccessKey(false);
            r.setHasSecretKey(false);
            r.setDownloadMode("streamed");
            return r;
        }
        r.setEndpoint(s.endpoint);
        r.setPublicEndpoint(s.publicEndpoint);
        r.setRegion(s.region);
        r.setValidateSsl(s.validateSsl);
        r.setHasAccessKey(StringUtils.isNotBlank(s.accessKeyEnc));
        r.setHasSecretKey(StringUtils.isNotBlank(s.secretKeyEnc));
        r.setConfigured(StringUtils.isNotBlank(s.endpoint) && StringUtils.isNotBlank(s.accessKeyEnc) && StringUtils.isNotBlank(s.secretKeyEnc));
        r.setDownloadMode(StringUtils.isNotBlank(s.publicEndpoint) ? "presigned" : "streamed");
        r.setLastResult(s.lastResult);
        r.setLastTested(date(s.lastTested));
        r.setUpdated(date(s.updated));
        return r;
    }

    @Override
    public RecoveryLabEvidenceStoreResponse updateStore(String endpoint, String publicEndpoint, String region, Boolean validateSsl, String accessKey, String secretKey) {
        access.requireRootAdmin();
        try {
            return toResponse(storeSettings.update(endpoint, publicEndpoint, region, validateSsl, accessKey, secretKey, access.callerUserId()));
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    @Override
    public RecoveryLabEvidenceStoreResponse testStore(boolean settingsOnly) {
        access.requireRootAdmin();
        if (settingsOnly) {
            return toResponse(storeSettings.load());
        }
        return toResponse(storeSettings.test(access.callerUserId()));
    }

    // ---------------------------------------------------------------- plumbing

    @Override
    public boolean start() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RecoveryLabs-evidence-purge");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    if (storeSettings.configured()) {
                        int n = purger.purgeExpired();
                        if (n > 0) {
                            LOG.info("Recovery Labs evidence purge removed {} artefacts", n);
                        }
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Recovery Labs evidence purge failed: {}", e.getMessage());
                }
            }
        }, 15, 24 * 60, TimeUnit.MINUTES);
        return true;
    }

    @Override
    public boolean stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        return true;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListRecoveryLabWorkersCmd.class);
        cmds.add(AddRecoveryLabWorkerCmd.class);
        cmds.add(UpdateRecoveryLabWorkerCmd.class);
        cmds.add(DeleteRecoveryLabWorkerCmd.class);
        cmds.add(TestRecoveryLabWorkerCmd.class);
        cmds.add(ListRecoveryLabEvidenceCmd.class);
        cmds.add(DownloadRecoveryLabEvidenceCmd.class);
        cmds.add(UpdateRecoveryLabEvidenceStoreCmd.class);
        cmds.add(TestRecoveryLabEvidenceStoreCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return EvidenceService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return EvidenceConfig.all();
    }
}
