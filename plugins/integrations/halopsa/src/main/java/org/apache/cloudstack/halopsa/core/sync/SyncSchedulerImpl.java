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
package org.apache.cloudstack.halopsa.core.sync;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloBudgetException;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.SyncContext;
import org.apache.cloudstack.halopsa.spi.SyncScheduler;
import org.apache.cloudstack.halopsa.spi.SyncTask;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;

/**
 * Poll framework (DESIGN section 5). Each stream has its own single-thread executor, a {@code ManagedContextRunnable} (so DAOs work) and a
 * {@code GlobalLock("halopsa.<stream>")} so only one management server works a stream at a time. State lives in {@code halo_sync_cursor}.
 * A budget skip is neither a success nor a failure; more than three consecutive failures raise an alert (and another on recovery).
 */
public class SyncSchedulerImpl implements SyncScheduler {
    private static final Logger LOG = LogManager.getLogger(SyncSchedulerImpl.class);
    static final int ALERT_AFTER_FAILURES = 3;
    private static final long START_DELAY_MS = 90_000L;
    private static final long DISABLED_RECHECK_MS = 60_000L;

    @Inject
    private HaloAlerts alerts;
    @Inject
    private HaloMetrics metrics;

    private static class Stream {
        final String name;
        final Supplier<Duration> interval;
        final SyncTask task;
        final ScheduledExecutorService executor;
        final AtomicBoolean running = new AtomicBoolean(false);

        Stream(String name, Supplier<Duration> interval, SyncTask task) {
            this.name = name;
            this.interval = interval;
            this.task = task;
            this.executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("HaloSync-" + name));
        }
    }

    private final Map<String, Stream> streams = new ConcurrentHashMap<>();
    private volatile boolean started;

    @Override
    public void register(String stream, Supplier<Duration> interval, SyncTask task) {
        Stream s = new Stream(stream, interval, task);
        if (streams.putIfAbsent(stream, s) != null) {
            s.executor.shutdownNow();
            throw new IllegalStateException("Sync stream already registered: " + stream);
        }
        if (started) {
            scheduleNext(s, START_DELAY_MS);
        }
    }

    /** Starts scheduling every registered stream (called by the core manager's {@code start()}). */
    public void start() {
        started = true;
        for (Stream s : streams.values()) {
            scheduleNext(s, START_DELAY_MS);
        }
    }

    public void stop() {
        started = false;
        for (Stream s : streams.values()) {
            s.executor.shutdownNow();
        }
    }

    private void scheduleNext(Stream s, long delayMs) {
        if (!started || s.executor.isShutdown()) {
            return;
        }
        try {
            s.executor.schedule(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    try {
                        Duration d = s.interval.get();
                        if (d != null && !d.isZero() && !d.isNegative()) {
                            runOnce(s);
                        }
                    } finally {
                        Duration next = s.interval.get();
                        scheduleNext(s, next == null || next.isZero() || next.isNegative() ? DISABLED_RECHECK_MS : next.toMillis());
                    }
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            LOG.debug("Stream {} is shut down", s.name);
        }
    }

    @Override
    public boolean runNow(String stream) {
        Stream s = streams.get(stream);
        if (s == null || s.running.get()) {
            return false;
        }
        s.executor.submit(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                runOnce(s);
            }
        });
        return true;
    }

    @Override
    public List<String> streams() {
        return new ArrayList<>(streams.keySet());
    }

    void runOnce(Stream s) {
        if (!s.running.compareAndSet(false, true)) {
            return;
        }
        GlobalLock lock = GlobalLock.getInternLock("halopsa." + s.name);
        try {
            if (!lock.lock(0)) {
                return;
            }
            try {
                execute(s);
            } finally {
                lock.unlock();
            }
        } catch (RuntimeException e) {
            LOG.warn("HaloPSA stream {} could not run: {}", s.name, e.getMessage(), e);
        } finally {
            lock.releaseRef();
            s.running.set(false);
        }
    }

    private void execute(Stream s) {
        ensureRow(s.name);
        Row cur = HaloDb.queryOne("SELECT cursor_value, consecutive_failures FROM cloud.halo_sync_cursor WHERE stream = ?", s.name);
        String[] cursor = {cur == null ? null : cur.str("cursor_value")};
        boolean[] changed = {false};
        SyncContext ctx = new SyncContext() {
            @Override
            public String stream() {
                return s.name;
            }

            @Override
            public String cursor() {
                return cursor[0];
            }

            @Override
            public void setCursor(String value) {
                cursor[0] = value;
                changed[0] = true;
            }
        };
        int failures = cur == null ? 0 : cur.integer("consecutive_failures", 0);
        Instant now = Instant.now();
        try {
            s.task.run(ctx);
            HaloDb.update("UPDATE cloud.halo_sync_cursor SET last_run = ?, last_success = ?, last_error = NULL, consecutive_failures = 0, cursor_value = ? WHERE stream = ?",
                    now, now, cursor[0], s.name);
            if (alerts != null && failures > ALERT_AFTER_FAILURES) {
                alerts.raiseOnTransition("stream." + s.name, HaloAlerts.State.OK, "HaloPSA stream failing: " + s.name, "The " + s.name + " stream succeeded again.");
            }
        } catch (HaloBudgetException e) {
            HaloDb.update("UPDATE cloud.halo_sync_cursor SET last_run = ?, last_error = ? WHERE stream = ?", now, "budget_skipped", s.name);
            if (metrics != null) {
                metrics.counter("halopsa_api_budget_skips_total", 1, "class", "poll");
            }
        } catch (Exception e) {
            failures++;
            String err = StringUtils.abbreviate(e.getClass().getSimpleName() + ": " + e.getMessage(), 2000);
            HaloDb.update("UPDATE cloud.halo_sync_cursor SET last_run = ?, last_error = ?, consecutive_failures = ? WHERE stream = ?", now, err, failures, s.name);
            LOG.warn("HaloPSA stream {} failed ({} in a row): {}", s.name, failures, err);
            if (alerts != null) {
                alerts.raiseOnTransition("stream." + s.name, failures > ALERT_AFTER_FAILURES ? HaloAlerts.State.FAULT : HaloAlerts.State.OK,
                        "HaloPSA stream failing: " + s.name, "The " + s.name + " stream failed " + failures + " times in a row. Last error: " + err);
            }
        }
    }

    private static void ensureRow(String stream) {
        HaloDb.update("INSERT INTO cloud.halo_sync_cursor (provider_id, stream) VALUES (NULL, ?) ON DUPLICATE KEY UPDATE stream = stream", stream);
    }
}
