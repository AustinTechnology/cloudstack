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
package org.apache.cloudstack.licensing.engine;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.assign.FrozenGuard;
import org.apache.cloudstack.licensing.core.LicensingAlertEvaluator;
import org.apache.cloudstack.licensing.core.LicensingConfig;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;

/**
 * Runs the cycle (DESIGN 4.1, 7.1) on its own single-thread executor inside {@link ManagedContextRunnable}, on one management server at a time
 * ({@code GlobalLock licensing.sampler}): sample the VM records, close every finished GMT day that is not closed yet (gap fill, evaluate, mark final),
 * evaluate the open day, then evaluate the alerts. A failure keeps the previous state and the next tick tries again.
 */
public class SamplerScheduler {
    private static final Logger LOG = LogManager.getLogger(SamplerScheduler.class);
    private static final long START_DELAY_SECONDS = 120L;
    private static final long DISABLED_RECHECK_SECONDS = 60L;
    private static final int LOCK_TIMEOUT_SECONDS = 0;

    @Inject
    private VmSampler sampler;
    @Inject
    private DayEvaluator evaluator;
    @Inject
    private FrozenGuard guard;
    @Inject
    private LicensingAlertEvaluator alerts;

    private ScheduledExecutorService executor;
    private volatile boolean started;

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("LicensingSampler"));
        scheduleNext(START_DELAY_SECONDS);
    }

    public synchronized void stop() {
        started = false;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void scheduleNext(long delaySeconds) {
        if (!started || executor.isShutdown()) {
            return;
        }
        executor.schedule(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                long next = DISABLED_RECHECK_SECONDS;
                try {
                    Integer minutes = LicensingConfig.SampleIntervalMinutes.value();
                    if (Boolean.TRUE.equals(LicensingConfig.Enabled.value()) && minutes != null && minutes > 0) {
                        withLock(() -> cycle(Instant.now()));
                        next = TimeUnit.MINUTES.toSeconds(minutes);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Licensing cycle failed, will retry: {}", e.getMessage());
                    LOG.debug("Licensing cycle failure", e);
                } finally {
                    scheduleNext(next);
                }
            }
        }, delaySeconds, TimeUnit.SECONDS);
    }

    private static void withLock(Runnable r) {
        GlobalLock lock = GlobalLock.getInternLock("licensing.sampler");
        try {
            if (!lock.lock(LOCK_TIMEOUT_SECONDS)) {
                return;
            }
            try {
                r.run();
            } finally {
                lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    /** Sample, close finished days, evaluate today, evaluate alerts. */
    void cycle(Instant now) {
        sampler.sample(now);
        LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        closeFinishedDays(today);
        evaluator.evaluate(today, false);
        alerts.run(today);
    }

    private void closeFinishedDays(LocalDate today) {
        Row last = LicensingDb.queryOne("SELECT MAX(day) AS d FROM cloud.spla_day WHERE closed = 1");
        LocalDate from;
        if (last != null && last.date("d") != null) {
            from = last.date("d").plusDays(1);
        } else {
            Row first = LicensingDb.queryOne("SELECT MIN(day) AS d FROM cloud.spla_vm_day");
            if (first == null || first.date("d") == null) {
                return;
            }
            from = first.date("d");
        }
        for (LocalDate d = from; d.isBefore(today); d = d.plusDays(1)) {
            evaluator.evaluate(d, true);
        }
    }

    /**
     * {@code refreshSplaUsage}: sample now, then evaluate the day again. A frozen day is refused with the period named. Today stays open, a finished
     * day is evaluated as closed.
     */
    public DayEvaluator.Outcome refresh(LocalDate day) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate d = day == null ? today : day;
        if (d.isAfter(today)) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "day " + d + " is in the future");
        }
        guard.requireOpen(d, d, "Refreshing this day");
        DayEvaluator.Outcome[] out = new DayEvaluator.Outcome[1];
        withLock(() -> {
            sampler.sample(Instant.now());
            out[0] = evaluator.evaluate(d, d.isBefore(today));
            alerts.run(today);
        });
        if (out[0] == null) {
            throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Another management server is running the sampler; try again in a minute");
        }
        return out[0];
    }
}
