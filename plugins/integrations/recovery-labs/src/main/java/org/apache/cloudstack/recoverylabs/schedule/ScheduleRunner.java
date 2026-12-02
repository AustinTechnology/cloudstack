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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.RlAlerts;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RunControl;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One tick of the scheduler (DESIGN 3.5). Fires every due schedule through {@link RunControl#enqueue}, and closes the queued runs of earlier fires
 * that waited longer than their window. It owns no thread: {@link ScheduleManagerImpl} calls {@link #tick} every 60 s inside a ManagedContextRunnable.
 * Admission, not this class, decides when a queued run starts.
 */
public class ScheduleRunner {
    private static final Logger LOG = LogManager.getLogger(ScheduleRunner.class);
    static final String SKIP_ACTIVE = "Skipped (previous run still active)";
    static final String SKIP_NO_CAPACITY = "Skipped (no capacity)";
    /** Skips in a row that raise alert 125. */
    static final int ALERT_AFTER = 3;
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z", Locale.ENGLISH);

    private final ScheduleStore schedules;
    private final RlStore core;
    private final RunControl control;
    private final RlAlerts alerts;
    private final ScheduleSettings settings;
    private final Clock clock;

    public ScheduleRunner(ScheduleStore schedules, RlStore core, RunControl control, RlAlerts alerts, ScheduleSettings settings, Clock clock) {
        this.schedules = schedules;
        this.core = core;
        this.control = control;
        this.alerts = alerts;
        this.settings = settings;
        this.clock = clock;
    }

    /** Pending waits first, so a queued run that is past its window is closed before the same schedule fires again. */
    public void tick() {
        Instant now = clock.instant();
        for (Schedule s : schedules.pending()) {
            try {
                settle(s, now);
            } catch (RuntimeException e) {
                LOG.warn("Recovery Labs schedule {} could not be checked: {}", s.uuid, e.getMessage());
            }
        }
        for (Schedule s : schedules.due(now)) {
            try {
                fire(s, now);
            } catch (RuntimeException e) {
                LOG.warn("Recovery Labs schedule {} could not fire: {}", s.uuid, e.getMessage());
            }
        }
    }

    private void fire(Schedule s, Instant now) {
        ZoneId zone = settings.zone();
        Instant planned = s.nextFire;
        // A validated cron always has a next fire; the one-day fallback only keeps a row from firing every tick if the zone rules ever change under it
        Instant next = CronRules.next(s.cron, zone, now);
        if (!schedules.claimFire(s.id, planned, next == null ? now.plus(Duration.ofDays(1)) : next, now)) {
            return;
        }
        Job job = core.findJob(s.jobId);
        if (job == null) {
            schedules.delete(s.id);
            return;
        }
        if (Duration.between(planned, now).toMinutes() > s.windowEndMinutes) {
            control.recordSkipped(job.id, "Skipped (missed: Recovery Labs was not running at " + planned.atZone(zone).format(SHOWN) + ")");
            return;
        }
        if (!"Enabled".equalsIgnoreCase(job.state)) {
            control.recordSkipped(job.id, "Skipped (verification job is disabled)");
            return;
        }
        if (control.hasActiveRun(job.id)) {
            control.recordSkipped(job.id, SKIP_ACTIVE);
            return;
        }
        try {
            RunRef run = control.enqueue(job.id, Trigger.SCHEDULE, null, false, null);
            schedules.setRun(s.id, run.id);
        } catch (IllegalStateException e) {
            // another path queued a run between the check and the enqueue, or the mode is off
            control.recordSkipped(job.id, control.hasActiveRun(job.id) ? SKIP_ACTIVE : "Skipped (" + e.getMessage() + ")");
        }
    }

    private void settle(Schedule s, Instant now) {
        Run run = s.lastRunId == null ? null : core.findRun(s.lastRunId);
        if (run == null || !Phase.QUEUED.name().equals(run.phase)) {
            // it left the queue: it started (capacity was found), or somebody cancelled it, which is not a capacity miss
            boolean cancelledUnstarted = run != null && run.started == null && Result.CANCELLED.label().equals(run.result);
            schedules.settlePending(s.id, s.lastRunId == null ? 0 : s.lastRunId, cancelledUnstarted ? s.noCapacitySkips : 0);
            return;
        }
        if (run.queued == null || run.queued.plus(Duration.ofMinutes(s.windowEndMinutes)).isAfter(now)) {
            return;
        }
        try {
            control.cancel(run.id, null);
        } catch (IllegalStateException e) {
            return; // it left the queue just now, or another server closed it; the next tick sees the new phase
        }
        int skips = s.noCapacitySkips + 1;
        if (!schedules.settlePending(s.id, run.id, skips)) {
            return;
        }
        control.recordSkipped(run.jobId, SKIP_NO_CAPACITY);
        if (skips % ALERT_AFTER == 0) {
            Job job = core.findJob(run.jobId);
            alerts.raise("Recovery Labs: scheduled verification runs are not getting capacity",
                    "The verification job " + (job == null ? "#" + run.jobId : job.name) + " has had " + skips + " scheduled runs in a row that could not start within "
                            + s.windowEndMinutes + " minutes of their fire time and were cancelled. Check Recovery Labs, Capacity, and the readiness of the lab target.");
        }
    }
}
