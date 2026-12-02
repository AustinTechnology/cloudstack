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
package org.apache.cloudstack.recoverylabs.schedule;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.schedule.api.command.CreateRecoveryLabScheduleCmd;
import org.apache.cloudstack.recoverylabs.schedule.api.command.DeleteRecoveryLabScheduleCmd;
import org.apache.cloudstack.recoverylabs.schedule.api.command.ListRecoveryLabSchedulesCmd;
import org.apache.cloudstack.recoverylabs.schedule.api.command.UpdateRecoveryLabScheduleCmd;
import org.apache.cloudstack.recoverylabs.schedule.api.response.RecoveryLabScheduleResponse;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlAlerts;
import org.apache.cloudstack.recoverylabs.spi.RunControl;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;

/**
 * The scheduler lane's manager: the four schedule commands and the 60 s tick (DESIGN 3.5). Roles: a Root Admin always; a Domain Admin only for the
 * jobs of a domain they may see and only while {@code recoverylabs.customer.schedule.enabled} is true for it; a User reads. Failures reach the caller as
 * {@link ServerApiException}, because a plain runtime exception shows as "Internal error executing command".
 */
public class ScheduleManagerImpl extends ManagerBase implements ScheduleService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(ScheduleManagerImpl.class);
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z", Locale.ENGLISH);
    static final int DEFAULT_WINDOW_MINUTES = 120;
    static final int MIN_WINDOW_MINUTES = 5;
    static final int MAX_WINDOW_MINUTES = 1440;

    @Inject
    private ScheduleStore store;
    @Inject
    private RlStore core;
    @Inject
    private RlAccess access;
    @Inject
    private HistoryService history;
    @Inject
    private RunControl control;
    @Inject
    private RlAlerts alerts;
    @Inject
    private DomainDao domainDao;
    @Inject
    private AccountManager accountManager;

    private ScheduleSettings settings = new ScheduleSettings.Config();
    private Clock clock = Clock.systemUTC();
    private ScheduledExecutorService executor;

    public ScheduleManagerImpl() {
    }

    /** For tests. */
    public ScheduleManagerImpl(ScheduleStore store, RlStore core, RlAccess access, HistoryService history, DomainDao domainDao, AccountManager accountManager,
            ScheduleSettings settings, Clock clock) {
        this.store = store;
        this.core = core;
        this.access = access;
        this.history = history;
        this.domainDao = domainDao;
        this.accountManager = accountManager;
        this.settings = settings;
        this.clock = clock;
    }

    private static ServerApiException invalid(String message) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, message);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    // ---------------------------------------------------------------- the tick

    @Override
    public boolean start() {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RecoveryLabs-schedule");
            t.setDaemon(true);
            return t;
        });
        ScheduleRunner runner = new ScheduleRunner(store, core, control, alerts, settings, clock);
        // The first tick waits for core to have installed the schema (SchemaInstaller runs when core's manager is configured)
        executor.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    runner.tick();
                } catch (RuntimeException e) {
                    LOG.warn("Recovery Labs schedule tick failed: {}", e.getMessage());
                }
            }
        }, 90, 60, TimeUnit.SECONDS);
        return true;
    }

    @Override
    public boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    // ---------------------------------------------------------------- access

    /** Create, change or delete a schedule of a job of this domain. */
    private void requireManage(long domainId) {
        access.requireRead(domainId);
        if (access.isRootAdmin()) {
            return;
        }
        if (!accountManager.isDomainAdmin(CallContext.current().getCallingAccount().getId())) {
            throw refuse("Only a Domain Admin can change schedules; your role is read-only");
        }
        if (!settings.customerScheduleEnabled(domainId)) {
            throw refuse("Changing schedules is not enabled for your domain (" + ScheduleConfig.CustomerScheduleEnabled.key() + " is false); ask your provider");
        }
    }

    private Job job(String uuid) {
        Job j = uuid == null ? null : core.findJobByUuid(uuid);
        if (j == null) {
            throw invalid("Unknown verification job " + uuid);
        }
        return j;
    }

    private Schedule schedule(String uuid) {
        Schedule s = uuid == null ? null : store.findByUuid(uuid);
        if (s == null) {
            throw invalid("Unknown schedule " + uuid);
        }
        return s;
    }

    private static String parseState(String state, String dflt) {
        String s = StringUtils.trimToNull(state);
        if (s == null) {
            return dflt;
        }
        if (s.equalsIgnoreCase(Schedule.ACTIVE)) {
            return Schedule.ACTIVE;
        }
        if (s.equalsIgnoreCase(Schedule.PAUSED)) {
            return Schedule.PAUSED;
        }
        throw invalid("state must be Active or Paused");
    }

    private static int window(Integer v, int dflt) {
        int w = v == null ? dflt : v;
        if (w < MIN_WINDOW_MINUTES || w > MAX_WINDOW_MINUTES) {
            throw invalid("windowendminutes must be between " + MIN_WINDOW_MINUTES + " and " + MAX_WINDOW_MINUTES);
        }
        return w;
    }

    /** The checked, normalised cron and its first fire; a refusal says why. */
    private Instant checkCron(String cron) {
        try {
            return CronRules.check(cron, settings.zone(), settings.minIntervalMinutes(), clock.instant());
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
    }

    private void record(Job job, String event, String text) {
        history.record("job", job.uuid, event, text, access.callerUserId());
    }

    // ---------------------------------------------------------------- commands 45-48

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

    private String shown(Instant i) {
        return i == null ? null : i.atZone(settings.zone()).format(SHOWN);
    }

    private RecoveryLabScheduleResponse toResponse(Schedule s, Job job) {
        RecoveryLabScheduleResponse r = new RecoveryLabScheduleResponse();
        r.setId(s.uuid);
        r.setVerificationJobId(job.uuid);
        r.setVerificationJobName(job.name);
        DomainVO d = domainDao.findById(job.domainId);
        r.setDomainId(d == null ? null : d.getUuid());
        r.setDomain(d == null ? null : d.getName());
        r.setCron(s.cron);
        r.setTimezone(settings.zone().getId());
        r.setWindowEndMinutes(s.windowEndMinutes);
        r.setState(s.state);
        r.setNextFire(date(s.nextFire));
        r.setNextFireShown(shown(s.nextFire));
        r.setLastFire(date(s.lastFire));
        r.setLastFireShown(shown(s.lastFire));
        if (s.lastRunId != null) {
            org.apache.cloudstack.recoverylabs.core.RlModel.Run run = core.findRun(s.lastRunId);
            if (run != null) {
                r.setLastRunId(run.uuid);
                r.setLastRunResult(run.result);
                r.setLastRunStatus(run.status);
            }
        }
        r.setNoCapacitySkips(s.noCapacitySkips);
        r.setCreatedBy(userName(s.createdBy));
        r.setCreated(date(s.created));
        return r;
    }

    @Override
    public List<RecoveryLabScheduleResponse> listSchedules(String id, String verificationJobId, Long domainId) {
        List<RecoveryLabScheduleResponse> out = new ArrayList<>();
        for (Schedule s : store.list()) {
            if (id != null && !id.equals(s.uuid)) {
                continue;
            }
            Job job = core.findJob(s.jobId);
            if (job == null || (verificationJobId != null && !verificationJobId.equals(job.uuid)) || (domainId != null && domainId != job.domainId)) {
                continue;
            }
            if (!access.mayRead(job.domainId)) {
                continue;
            }
            out.add(toResponse(s, job));
        }
        return out;
    }

    @Override
    public RecoveryLabScheduleResponse createSchedule(Params p) {
        Job job = job(p.verificationJobId);
        requireManage(job.domainId);
        Schedule s = new Schedule();
        s.jobId = job.id;
        s.cron = CronRules.normalise(StringUtils.defaultString(p.cron));
        Instant first = checkCron(s.cron);
        s.windowEndMinutes = window(p.windowEndMinutes, DEFAULT_WINDOW_MINUTES);
        s.state = parseState(p.state, Schedule.ACTIVE);
        s.nextFire = Schedule.ACTIVE.equals(s.state) ? first : null;
        s.createdBy = access.callerUserId();
        store.insert(s);
        record(job, "SCHEDULE_CREATED", "Schedule " + s.cron + " (" + settings.zone().getId() + ") added, " + s.state + ", window " + s.windowEndMinutes + " min"
                + (s.nextFire == null ? "" : ", next run " + shown(s.nextFire)));
        return toResponse(s, job);
    }

    @Override
    public RecoveryLabScheduleResponse updateSchedule(String id, Params p) {
        Schedule s = schedule(id);
        Job job = core.findJob(s.jobId);
        if (job == null) {
            throw invalid("The verification job of this schedule no longer exists");
        }
        requireManage(job.domainId);
        List<String> changed = new ArrayList<>();
        String before = s.state;
        boolean recompute = false;
        if (StringUtils.isNotBlank(p.cron)) {
            String c = CronRules.normalise(p.cron);
            if (!c.equals(s.cron)) {
                checkCron(c);
                s.cron = c;
                changed.add("cron " + c);
                recompute = true;
            }
        }
        if (p.windowEndMinutes != null && p.windowEndMinutes != s.windowEndMinutes) {
            s.windowEndMinutes = window(p.windowEndMinutes, s.windowEndMinutes);
            changed.add("window " + s.windowEndMinutes + " min");
        }
        s.state = parseState(p.state, s.state);
        if (!s.state.equals(before)) {
            recompute = recompute || Schedule.ACTIVE.equals(s.state);
        }
        if (Schedule.PAUSED.equals(s.state)) {
            s.nextFire = null;
        } else if (recompute || s.nextFire == null) {
            s.nextFire = CronRules.next(s.cron, settings.zone(), clock.instant());
        }
        store.saveEdit(s);
        if (!s.state.equals(before)) {
            record(job, Schedule.PAUSED.equals(s.state) ? "SCHEDULE_PAUSED" : "SCHEDULE_RESUMED",
                    "Schedule " + s.cron + (Schedule.PAUSED.equals(s.state) ? " paused" : " resumed, next run " + shown(s.nextFire)));
        }
        if (!changed.isEmpty()) {
            record(job, "SCHEDULE_UPDATED", "Schedule changed: " + String.join(", ", changed)
                    + (s.nextFire == null ? "" : ", next run " + shown(s.nextFire)));
        }
        return toResponse(s, job);
    }

    @Override
    public void deleteSchedule(String id) {
        Schedule s = schedule(id);
        Job job = core.findJob(s.jobId);
        if (job != null) {
            requireManage(job.domainId);
        } else {
            access.requireRootAdmin();
        }
        store.delete(s.id);
        if (job != null) {
            record(job, "SCHEDULE_DELETED", "Schedule " + s.cron + " deleted");
        }
    }

    // ---------------------------------------------------------------- plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListRecoveryLabSchedulesCmd.class);
        cmds.add(CreateRecoveryLabScheduleCmd.class);
        cmds.add(UpdateRecoveryLabScheduleCmd.class);
        cmds.add(DeleteRecoveryLabScheduleCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return ScheduleService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return ScheduleConfig.all();
    }
}
