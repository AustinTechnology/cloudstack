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
package org.apache.cloudstack.voice.core;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.spi.SyncContext;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.SyncTask;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.VoiceBudgetException;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;

/**
 * One scheduled executor per stream (DESIGN 3.1). Each run takes {@code GlobalLock("voice.<stream>.<target>")}, so two management servers never
 * run the same stream, and keeps its cursor in {@code voice_sync_cursor}. A budget refusal skips the cycle quietly; any other failure keeps the
 * previous state and counts toward an alert after three in a row.
 */
public class SyncSchedulerImpl implements SyncScheduler {
    private static final Logger LOG = LogManager.getLogger(SyncSchedulerImpl.class);
    static final int ALERT_AFTER_FAILURES = 3;
    private static final long START_DELAY_MS = 90_000L;
    private static final long DISABLED_RECHECK_MS = 60_000L;

    @Inject
    private VoiceAlerts alerts;

    private static class Stream {
        final String name;
        final Supplier<List<Long>> targets;
        final Supplier<Duration> interval;
        final SyncTask task;
        final ScheduledExecutorService executor;
        final AtomicBoolean running = new AtomicBoolean(false);

        Stream(String name, Supplier<List<Long>> targets, Supplier<Duration> interval, SyncTask task) {
            this.name = name;
            this.targets = targets;
            this.interval = interval;
            this.task = task;
            this.executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("VoiceSync-" + name));
        }
    }

    private final Map<String, Stream> streams = new ConcurrentHashMap<>();
    private volatile boolean started;

    @Override
    public void register(String stream, Supplier<List<Long>> targets, Supplier<Duration> interval, SyncTask task) {
        Stream s = new Stream(stream, targets, interval, task);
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
        } catch (RejectedExecutionException e) {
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

    private void runOnce(Stream s) {
        if (!s.running.compareAndSet(false, true)) {
            return;
        }
        try {
            List<Long> targets = s.targets.get();
            for (Long t : targets == null ? new ArrayList<Long>() : targets) {
                runTarget(s, t);
            }
        } catch (RuntimeException e) {
            LOG.warn("Voice stream {} could not run: {}", s.name, e.getMessage(), e);
        } finally {
            s.running.set(false);
        }
    }

    private void runTarget(Stream s, long target) {
        GlobalLock lock = GlobalLock.getInternLock("voice." + s.name + "." + target);
        try {
            if (!lock.lock(0)) {
                return;
            }
            try {
                execute(s, target);
            } finally {
                lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    private void execute(Stream s, long target) {
        VoiceDb.update("INSERT INTO cloud.voice_sync_cursor (stream, target_id) VALUES (?, ?) ON DUPLICATE KEY UPDATE stream = stream", s.name, target);
        Row cur = VoiceDb.queryOne("SELECT cursor_value, consecutive_failures FROM cloud.voice_sync_cursor WHERE stream = ? AND target_id = ?", s.name, target);
        String[] cursor = {cur == null ? null : cur.str("cursor_value")};
        SyncContext ctx = new SyncContext() {
            @Override
            public String stream() {
                return s.name;
            }

            @Override
            public long target() {
                return target;
            }

            @Override
            public String cursor() {
                return cursor[0];
            }

            @Override
            public void setCursor(String value) {
                cursor[0] = value;
            }
        };
        int failures = cur == null ? 0 : cur.integer("consecutive_failures", 0);
        Instant now = Instant.now();
        String key = "stream." + s.name + "." + target;
        try {
            s.task.run(ctx);
            VoiceDb.update("UPDATE cloud.voice_sync_cursor SET last_run = ?, last_ok = ?, last_error = NULL, consecutive_failures = 0, cursor_value = ? WHERE stream = ? AND target_id = ?",
                    now, now, cursor[0], s.name, target);
            if (alerts != null && failures > ALERT_AFTER_FAILURES) {
                alerts.raiseOnTransition(key, VoiceAlerts.State.OK, "Voice stream failing: " + s.name, "The " + s.name + " stream succeeded again.");
            }
        } catch (VoiceBudgetException e) {
            VoiceDb.update("UPDATE cloud.voice_sync_cursor SET last_run = ?, last_error = ? WHERE stream = ? AND target_id = ?", now, "budget_skipped", s.name, target);
        } catch (Exception e) {
            failures++;
            String err = StringUtils.abbreviate(e.getClass().getSimpleName() + ": " + e.getMessage(), 2000);
            VoiceDb.update("UPDATE cloud.voice_sync_cursor SET last_run = ?, last_error = ?, consecutive_failures = ? WHERE stream = ? AND target_id = ?",
                    now, err, failures, s.name, target);
            LOG.warn("Voice stream {} (target {}) failed ({} in a row): {}", s.name, target, failures, err);
            if (alerts != null) {
                alerts.raiseOnTransition(key, failures > ALERT_AFTER_FAILURES ? VoiceAlerts.State.FAULT : VoiceAlerts.State.OK, "Voice stream failing: " + s.name,
                        "The " + s.name + " stream failed " + failures + " times in a row. Last error: " + err);
            }
        }
    }
}
