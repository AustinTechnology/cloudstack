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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.core.LicensingConfig;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;

/**
 * Runs {@link WindowsAlertEvaluator} on its own single thread, on one management server at a time, once per sample interval and a few minutes after the
 * core cycle so it reads the day the sampler just wrote. Core's own cycle has no hook for lane alert subjects; if it gains one, this scheduler can go.
 */
public class WindowsAlertScheduler {
    private static final Logger LOG = LogManager.getLogger(WindowsAlertScheduler.class);
    private static final long START_DELAY_SECONDS = 240L;
    private static final long DISABLED_RECHECK_SECONDS = 60L;

    @Inject
    private WindowsAlertEvaluator evaluator;

    private ScheduledExecutorService executor;
    private volatile boolean started;

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("LicensingWindowsAlerts"));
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
                        withLock(() -> evaluator.run(LocalDate.now(ZoneOffset.UTC)));
                        next = TimeUnit.MINUTES.toSeconds(minutes);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Licensing windows alert cycle failed, will retry: {}", e.getMessage());
                } finally {
                    scheduleNext(next);
                }
            }
        }, delaySeconds, TimeUnit.SECONDS);
    }

    private static void withLock(Runnable r) {
        GlobalLock lock = GlobalLock.getInternLock("licensing.windows.alerts");
        try {
            if (!lock.lock(0)) {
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
}
