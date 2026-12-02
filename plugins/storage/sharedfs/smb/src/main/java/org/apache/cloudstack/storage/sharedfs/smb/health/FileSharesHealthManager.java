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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;

/** Runs the status poller on one thread and the Prometheus endpoint (DESIGN 9.4). No API commands. */
public class FileSharesHealthManager extends ManagerBase implements Configurable {
    /** The poller wakes this often and polls when {@code fileshares.health.interval} has passed, so a changed interval applies at once. */
    static final int TICK_SECONDS = 5;
    static final int MIN_INTERVAL_SECONDS = 15;

    @Inject
    private HealthPoller poller;
    @Inject
    private HealthStore store;
    @Autowired(required = false)
    private List<HealthContributor> contributors = new ArrayList<>();

    private ScheduledExecutorService executor;
    private MetricsServer metricsServer;
    private long lastPoll;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("FileShares-Health"));
        return true;
    }

    @Override
    public boolean start() {
        executor.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                tick(System.currentTimeMillis());
            }
        }, TICK_SECONDS, TICK_SECONDS, TimeUnit.SECONDS);
        Integer port = FileSharesHealthConfig.MetricsPort.value();
        if (port != null && port > 0) {
            metricsServer = new MetricsServer(port, FileSharesHealthConfig.MetricsAllowed::value, this::renderMetrics);
            metricsServer.start();
        }
        return true;
    }

    @Override
    public boolean stop() {
        executor.shutdownNow();
        if (metricsServer != null) {
            metricsServer.stop();
        }
        return true;
    }

    /** One scheduler tick; a failed pass is logged and the next tick tries again. */
    void tick(long nowMillis) {
        Integer configured = FileSharesHealthConfig.Interval.value();
        long interval = Math.max(MIN_INTERVAL_SECONDS, configured == null ? 60 : configured) * 1000L;
        if (nowMillis - lastPoll < interval) {
            return;
        }
        lastPoll = nowMillis;
        try {
            poller.pollOnce();
        } catch (RuntimeException e) {
            logger.warn("File Shares health poll failed: {}", e.getMessage());
        }
    }

    String renderMetrics() {
        return MetricsRenderer.render(store.liveServers(), contributors);
    }

    @Override
    public String getConfigComponentName() {
        return FileSharesHealthManager.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return FileSharesHealthConfig.keys();
    }
}
