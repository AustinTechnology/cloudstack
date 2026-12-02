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
package org.apache.cloudstack.licensing.directory;

import java.time.Instant;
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
 * The daily directory read (DESIGN 6.2) on its own single-thread executor inside {@link ManagedContextRunnable}, on one management server at a time
 * ({@code GlobalLock licensing.directory}). Every tick checks the settings: nothing is read unless {@code licensing.enabled} and
 * {@code licensing.directory.mode=live}, and only from {@code licensing.directory.read.hour.gmt}. Which sources are due is decided from the stored
 * readings (a source with no row for today), so a restart never reads twice and a missed hour is made up at the next tick.
 */
public class DirectoryScheduler {
    private static final Logger LOG = LogManager.getLogger(DirectoryScheduler.class);
    private static final long START_DELAY_SECONDS = 180L;
    private static final long TICK_SECONDS = TimeUnit.MINUTES.toSeconds(10);
    private static final int LOCK_TIMEOUT_SECONDS = 0;

    @Inject
    private DirectoryManagerImpl manager;

    private ScheduledExecutorService executor;
    private volatile boolean started;
    private boolean baselined;

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("LicensingDirectory"));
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
                try {
                    if (Boolean.TRUE.equals(LicensingConfig.Enabled.value()) && DirectoryConfig.live()) {
                        withLock(() -> tick(Instant.now()));
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Directory read cycle failed, will retry: {}", e.getMessage());
                    LOG.debug("Directory read cycle failure", e);
                } finally {
                    scheduleNext(TICK_SECONDS);
                }
            }
        }, delaySeconds, TimeUnit.SECONDS);
    }

    private static void withLock(Runnable r) {
        GlobalLock lock = GlobalLock.getInternLock("licensing.directory");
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

    void tick(Instant now) {
        if (!baselined) {
            manager.baseline(); // record the failing set before anything changes, so a restart never raises a stale transition
            baselined = true;
        }
        Integer hour = DirectoryConfig.ReadHourGmt.value();
        int from = hour == null ? 18 : Math.max(0, Math.min(23, hour));
        if (now.atZone(ZoneOffset.UTC).getHour() >= from) {
            manager.readDue(now);
        }
    }
}
