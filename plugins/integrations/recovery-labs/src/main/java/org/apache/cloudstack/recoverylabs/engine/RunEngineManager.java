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
package org.apache.cloudstack.recoverylabs.engine;

import java.time.Clock;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlAlerts;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RunControl;
import org.apache.cloudstack.utils.identity.ManagementServerNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.crypt.DBEncryptionUtil;

/**
 * Owns the engine's threads: a scheduler tick (admission and lease renewal, every 10 s), a sweeper (every 10 min) and a pool that runs admitted runs.
 * All of them run inside {@link ManagedContextRunnable}, or DAOs and the alert manager fail silently on those threads. It is also the bean the
 * scheduler lane injects as {@link RunControl}.
 */
public class RunEngineManager extends ManagerBase implements RunControl {
    private static final Logger LOG = LogManager.getLogger(RunEngineManager.class);

    @Inject
    private RlStore store;
    @Inject
    private HistoryService history;
    @Inject
    private RlAlerts alerts;
    @Inject
    private ResourceLog resourceLog;
    @Inject
    private RlServices services;

    private final EngineSettings settings = new EngineSettings();
    private final Clock clock = Clock.systemUTC();
    private RunControlImpl control;
    private OrphanService orphans;
    private RunEngine engine;
    private ExecutorService pool;
    private ScheduledExecutorService scheduler;

    @Override
    public boolean configure(String name, java.util.Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        control = new RunControlImpl(store, history, settings, clock);
        orphans = new OrphanService(store, services, new ResourceReaping(store, services), settings, history, alerts, clock);
        return true;
    }

    @Override
    public boolean start() {
        pool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "RecoveryLabs-run");
            t.setDaemon(true);
            return t;
        });
        Executor managed = task -> pool.execute(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                task.run();
            }
        });
        engine = new RunEngine(store, services, settings, history, alerts, resourceLog, clock, ManagementServerNode.getManagementServerId(),
                DBEncryptionUtil::decrypt, managed);
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RecoveryLabs-scheduler");
            t.setDaemon(true);
            return t;
        });
        scheduler.schedule(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    engine.recover();
                } catch (RuntimeException e) {
                    LOG.warn("Recovery Labs start-up recovery failed: {}", e.getMessage());
                }
            }
        }, 20, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    engine.tick();
                } catch (RuntimeException e) {
                    LOG.warn("Recovery Labs scheduler tick failed: {}", e.getMessage());
                }
            }
        }, 30, 10, TimeUnit.SECONDS);
        scheduler.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    orphans.sweepOnce();
                } catch (RuntimeException e) {
                    LOG.warn("Recovery Labs sweeper failed: {}", e.getMessage());
                }
            }
        }, 2, 10, TimeUnit.MINUTES);
        return true;
    }

    @Override
    public boolean stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        if (pool != null) {
            pool.shutdownNow();
        }
        return true;
    }

    public OrphanService orphans() {
        return orphans;
    }

    public RunControlImpl control() {
        return control;
    }

    @Override
    public RunRef enqueue(long jobId, Trigger trigger, Long userId, boolean dryRun, String restorePointPolicy) {
        return control.enqueue(jobId, trigger, userId, dryRun, restorePointPolicy);
    }

    @Override
    public boolean hasActiveRun(long jobId) {
        return control.hasActiveRun(jobId);
    }

    @Override
    public void cancel(long runId, Long userId) {
        control.cancel(runId, userId);
    }

    @Override
    public void recordSkipped(long jobId, String reason) {
        control.recordSkipped(jobId, reason);
    }
}
