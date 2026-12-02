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
package org.apache.cloudstack.recoverylabs.reports;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.reports.api.command.DownloadRecoveryLabReportCmd;
import org.apache.cloudstack.recoverylabs.reports.api.command.GenerateRecoveryLabReportCmd;
import org.apache.cloudstack.recoverylabs.reports.api.command.ListRecoveryLabReportsCmd;
import org.apache.cloudstack.recoverylabs.reports.api.command.SendRecoveryLabReportToHaloCmd;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportDownloadResponse;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportResponse;
import org.apache.cloudstack.recoverylabs.spi.EvidenceStore;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RunListener;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;

/**
 * The reports lane's bean: the four commands, the {@link RunListener} core calls when a run is finished, and a single-thread timer (inside
 * {@link ManagedContextRunnable}, or DAOs fail silently on it) for the monthly report on the 1st at 09:00 AWST and the retention purge.
 * Admin-only commands: generate and send. The list and download are scoped to the caller's domain and need {@code recoverylabs.enabled} for a customer.
 */
public class ReportManagerImpl extends ManagerBase implements ReportService, RunListener, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(ReportManagerImpl.class);
    private static final int LIST_LIMIT = 2000;

    @Inject
    private RlStore rl;
    @Inject
    private ReportStore store;
    @Inject
    private Names names;
    @Inject
    private EvidenceIndex evidenceIndex;
    @Inject
    private HaloGateway halo;
    @Inject
    private HistoryService history;
    @Inject
    private RlAccess access;
    @Inject
    private DomainDao domainDao;
    /** The evidence lane's store when it is installed. Not through RlServices: that bean lists this one as a RunListener. */
    @Autowired(required = false)
    private List<EvidenceStore> evidenceStores = new ArrayList<>();

    private ReportEngine engine;
    private ScheduledExecutorService timer;

    public ReportManagerImpl() {
    }

    ReportManagerImpl(RlStore rl, ReportStore store, Names names, RlAccess access, DomainDao domainDao, ReportEngine engine) {
        this.rl = rl;
        this.store = store;
        this.names = names;
        this.access = access;
        this.domainDao = domainDao;
        this.engine = engine;
    }

    private EvidenceStore evidenceStore() {
        return evidenceStores == null || evidenceStores.isEmpty() ? null : evidenceStores.get(0);
    }

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        engine = new ReportEngine(store, rl, new ReportBuilder(rl, names, evidenceIndex), this::evidenceStore, halo, history, Clock.systemUTC(),
                ReportConfig.RetentionReportDays::value);
        return true;
    }

    @Override
    public boolean start() {
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RecoveryLabs-reports");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    engine.tick();
                } catch (RuntimeException e) {
                    LOG.warn("Recovery Labs report timer failed: {}", e.getMessage());
                }
            }
        }, 2, 5, TimeUnit.MINUTES);
        return true;
    }

    @Override
    public boolean stop() {
        if (timer != null) {
            timer.shutdownNow();
        }
        return true;
    }

    /** The run is in REPORTING: write its report. A failure here never stops the run engine (it logs and goes on), and nothing is retried. */
    @Override
    public void finished(RunRef run, String result, boolean teardownComplete) {
        engine.onRunFinished(run, result, teardownComplete);
    }

    // ---------------------------------------------------------------- commands

    private static ServerApiException invalid(String message) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, message);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static Date date(java.time.Instant i) {
        return i == null ? null : Date.from(i);
    }

    private ReportRow report(String id) {
        ReportRow r = id == null ? null : store.findByUuid(id);
        if (r == null) {
            throw invalid("Report " + id + " does not exist");
        }
        return r;
    }

    RecoveryLabReportResponse response(ReportRow r, boolean admin) {
        RecoveryLabReportResponse x = new RecoveryLabReportResponse();
        x.setId(r.uuid);
        x.setKind(r.kind);
        x.setName(r.name);
        Domain d = domainDao == null ? null : domainDao.findById(r.domainId);
        x.setDomainId(d == null ? null : d.getUuid());
        x.setDomain(d == null ? names.domain(r.domainId) : d.getName());
        x.setHaloClientId(r.haloClientId);
        x.setHaloClientName(names.haloClient(r.haloClientId));
        x.setRunId(r.runUuid);
        if (r.jobId != null) {
            Job j = rl.findJob(r.jobId);
            x.setVerificationJobId(j == null ? null : j.uuid);
            x.setVerificationJobName(j == null ? null : j.name);
        }
        x.setPeriod(r.period);
        x.setTrigger(r.triggerKind);
        x.setResult(r.result);
        x.setSummary(r.summary);
        x.setSha256(r.sha256);
        x.setSize(r.size);
        x.setStorage(r.storeDetail);
        x.setGenerated(date(r.generated));
        if (admin) {
            x.setObjectKey(r.objectKey);
            x.setHaloNoteState(r.haloNoteState);
            x.setHaloNoteDetail(r.haloNoteDetail);
            x.setHaloNoteText(r.haloNoteText);
            x.setHaloTicketId(r.haloTicketId);
            x.setHaloSent(date(r.haloSent));
        }
        return x;
    }

    @Override
    public List<RecoveryLabReportResponse> listReports(String id, String runId, String kind, Long domainId, String period) {
        if (kind != null && !ReportRow.RUN.equals(kind) && !ReportRow.MONTHLY.equals(kind)) {
            throw invalid("kind is run or monthly");
        }
        if (period != null) {
            try {
                Periods.parse(period);
            } catch (IllegalArgumentException e) {
                throw invalid(e.getMessage());
            }
        }
        boolean admin = access.isRootAdmin();
        List<RecoveryLabReportResponse> out = new ArrayList<>();
        for (ReportRow r : store.list(domainId, runId, kind, period, LIST_LIMIT)) {
            if ((id != null && !id.equals(r.uuid)) || !access.mayRead(r.domainId)) {
                continue;
            }
            out.add(response(r, admin));
        }
        return out;
    }

    @Override
    public RecoveryLabReportResponse generate(String runId, Long domainId, String period) {
        access.requireRootAdmin();
        try {
            ReportRow row;
            if (runId != null) {
                Run run = rl.findRunByUuid(runId);
                if (run == null) {
                    throw invalid("Run " + runId + " does not exist");
                }
                row = engine.generateRun(run.id, access.callerUserId());
            } else if (domainId != null) {
                if (domainDao.findById(domainId) == null) {
                    throw invalid("The domain does not exist");
                }
                row = engine.generateMonthly(domainId, period != null ? period : Periods.previous(java.time.Instant.now()), "manual", access.callerUserId());
            } else {
                throw invalid("Give runid for a run report, or domainid (and period) for a monthly report");
            }
            return response(row, true);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        } catch (IllegalStateException e) {
            throw refuse(e.getMessage());
        }
    }

    @Override
    public RecoveryLabReportDownloadResponse download(String id) {
        ReportRow r = report(id);
        access.requireRead(r.domainId);
        try {
            ReportEngine.Download d = engine.download(r);
            RecoveryLabReportDownloadResponse x = new RecoveryLabReportDownloadResponse();
            x.setId(r.uuid);
            x.setName(d.name);
            x.setContentType(d.contentType);
            x.setSha256(d.sha256);
            x.setSize(d.size);
            x.setContent(d.content);
            x.setUrl(access.isRootAdmin() ? d.url : null);
            return x;
        } catch (IllegalStateException e) {
            throw refuse(e.getMessage());
        }
    }

    @Override
    public RecoveryLabReportResponse sendToHalo(String id) {
        access.requireRootAdmin();
        ReportRow r = report(id);
        try {
            return response(engine.sendToHalo(r.id), true);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        } catch (IllegalStateException e) {
            throw refuse(e.getMessage());
        }
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListRecoveryLabReportsCmd.class);
        cmds.add(GenerateRecoveryLabReportCmd.class);
        cmds.add(DownloadRecoveryLabReportCmd.class);
        cmds.add(SendRecoveryLabReportToHaloCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return ReportService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return ReportConfig.all();
    }
}
