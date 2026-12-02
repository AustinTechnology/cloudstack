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
package org.apache.cloudstack.unifios.setup;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.inject.Inject;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Events;
import org.apache.cloudstack.unifios.core.Sql;
import org.apache.cloudstack.unifios.core.UniFiOSConfig;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeApiFactory;
import org.apache.cloudstack.unifios.kube.KubeException;
import org.apache.cloudstack.unifios.kube.KubePaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.crypt.DBEncryptionUtil;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Claim and restore jobs (DESIGN 3.6, 4.1, 6.3) on their own 2-thread executor, because they take minutes. The reconciler submits a job when a
 * controller needs setup and none is running in this JVM; the job writes its progress into {@code uos_controller} and the reconciler only reads it.
 * A job abandoned by a management-server restart is picked up again: it restarts from the last safe step (before the restore POST, start again;
 * after it, poll progress). The platform never logs in to a console, and never puts the owner password in a log line.
 */
public class SetupJobs extends ManagerBase {
    private static final Logger LOG = LogManager.getLogger(SetupJobs.class);
    private static final long POLL_MS = 5000;
    private static final long RESTORE_POLL_MS = 10000;

    @Inject
    private KubeApiFactory kube;
    @Inject
    private BackupStaging staging;

    private final ExecutorService executor = Executors.newFixedThreadPool(2, new NamedThreadFactory("UniFiOSSetup"));
    private final Map<Long, Future<?>> running = new ConcurrentHashMap<>();

    /** True while a job for the controller is alive in this JVM. */
    public boolean isRunning(long controllerId) {
        Future<?> f = running.get(controllerId);
        return f != null && !f.isDone();
    }

    /** Starts the job for a controller whose pod is Ready. Marks setup {@code running} first, so only one management server picks it up. */
    public void submit(ControllerRow c, ClusterRow cluster) {
        if (isRunning(c.id)) {
            return;
        }
        if ("pending".equals(c.setupState)) {
            Db.update(Sql.CTL_UPDATE_SETUP, "running", Instant.now(), c.id);
            Events.record(c.id, Events.SETUP_STARTED, "Setup started (" + c.setupMode + ")");
        }
        Future<?> f = executor.submit(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    runSetup(c.id, cluster);
                } catch (RuntimeException e) {
                    LOG.warn("UniFi OS setup of controller {} stopped: {}", c.name, e.getClass().getSimpleName());
                    fail(c.id, "Setup failed: " + safe(e));
                } finally {
                    running.remove(c.id);
                }
            }
        });
        running.put(c.id, f);
    }

    @Override
    public boolean stop() {
        executor.shutdownNow();
        return true;
    }

    private static String safe(RuntimeException e) {
        if (e instanceof KubeException) {
            return e.getMessage();
        }
        return e.getClass().getSimpleName();
    }

    void runSetup(long controllerId, ClusterRow cluster) {
        Row row = Db.queryOne(Sql.CTL_BY_ID, controllerId);
        if (row == null) {
            return;
        }
        ControllerRow c = ControllerRow.from(row);
        KubeApi api = kube.open(cluster);
        ConsoleClient console = new ConsoleClient(api, c.namespace);
        Instant started = c.setupStarted == null ? Instant.now() : c.setupStarted;
        Duration limit = Duration.ofMinutes(UniFiOSConfig.SetupTimeoutMinutes.value());
        Instant deadline = started.plus(limit);

        detail(c.id, "Waiting for the console to start");
        awaitPodReady(api, c.namespace, deadline);
        // A job that was abandoned after the console was claimed has only the confirmation left.
        if (!console.isClaimed()) {
            awaitUnclaimed(console, deadline);
            if ("new".equals(c.setupMode)) {
                detail(c.id, "Creating the owner account");
                try {
                    console.claim(ConsoleClient.setupData(c.setupConsoleName == null ? c.name : c.setupConsoleName, c.setupUsername, password(c)));
                } catch (KubeException e) {
                    // The console keeps working after the proxy gives up on a slow reply; isSetup tells whether it took.
                    if (!e.isUnreachable()) {
                        throw e;
                    }
                    LOG.debug("Setup call of {} got no reply; waiting for isSetup", c.name);
                }
            } else {
                restore(c, console, deadline);
            }
        }
        detail(c.id, "Confirming the setup");
        awaitClaimed(console, deadline);
        finish(c);
    }

    private void restore(ControllerRow c, ConsoleClient console, Instant deadline) {
        JsonObject progress = console.progress();
        boolean restoreStarted = progress != null && inFlight(progress);
        if (!restoreStarted) {
            if (c.backupUploadId == null) {
                throw new IllegalStateException("No backup upload");
            }
            Row up = Db.queryOne(Sql.BK_BY_ID, c.backupUploadId);
            if (up == null || !"complete".equals(up.str("state"))) {
                throw new IllegalStateException("The backup upload is not complete");
            }
            detail(c.id, "Uploading the backup");
            long upId = up.lng("id", 0);
            int chunks = up.integer("chunks", 0);
            String remoteId = console.upload(up.str("filename"), up.lng("size_bytes", 0), () -> staging.open(upId, chunks));
            detail(c.id, "Starting the restore");
            try {
                console.restore(remoteId, ConsoleClient.setupData(c.setupConsoleName == null ? c.name : c.setupConsoleName, c.setupUsername, password(c)));
            } catch (KubeException e) {
                if (!e.isUnreachable()) {
                    throw e;
                }
                LOG.debug("Restore call of {} got no reply; following the progress", c.name);
            }
        }
        int last = c.restoreProgress;
        while (Instant.now().isBefore(deadline)) {
            JsonObject p = console.progress();
            if (p != null) {
                int pct = p.has("restoreProgress") && !p.get("restoreProgress").isJsonNull() ? p.get("restoreProgress").getAsInt() : last;
                String stateName = p.has("restoreState") && !p.get("restoreState").isJsonNull() ? p.get("restoreState").getAsString() : "";
                if (pct != last) {
                    Db.update(Sql.CTL_UPDATE_PROGRESS, pct, c.id);
                    for (int m : new int[] {25, 50, 75, 100}) {
                        if (last < m && pct >= m) {
                            Events.record(c.id, Events.RESTORE_PROGRESS, "Restore " + m + "%");
                        }
                    }
                    last = pct;
                }
                detail(c.id, "Restoring backup " + last + "%");
                if ("completed".equals(stateName)) {
                    console.acknowledge();
                    return;
                }
                if ("failed".equals(stateName) || "error".equals(stateName)) {
                    throw new IllegalStateException("The console reported the restore " + stateName);
                }
            }
            sleep(RESTORE_POLL_MS);
        }
        throw new IllegalStateException("The restore did not finish in time");
    }

    /**
     * A restore the console has already started (or finished): its state is set and is not idle, none, notStarted, failed or error. A console that is
     * waiting for its restore answers {@code {restoreProgress:0, restoreState:"notStarted"}}; the running state is {@code inProgress}. [Lab: seen on cks-test-137]
     */
    static boolean inFlight(JsonObject p) {
        String state = p.has("restoreState") && !p.get("restoreState").isJsonNull() ? p.get("restoreState").getAsString() : "";
        return !state.isEmpty() && !"idle".equals(state) && !"none".equals(state) && !"notStarted".equals(state) && !"failed".equals(state) && !"error".equals(state);
    }

    private void awaitPodReady(KubeApi api, String ns, Instant deadline) {
        while (Instant.now().isBefore(deadline)) {
            try {
                JsonObject pod = api.get(KubePaths.pod(ns, ConsoleClient.POD));
                JsonObject st = pod.getAsJsonObject("status");
                if (st != null && st.has("conditions")) {
                    for (JsonElement e : st.getAsJsonArray("conditions")) {
                        JsonObject cnd = e.getAsJsonObject();
                        if ("Ready".equals(cnd.get("type").getAsString()) && "True".equals(cnd.get("status").getAsString())) {
                            return;
                        }
                    }
                }
            } catch (KubeException e) {
                if (!e.isNotFound()) {
                    LOG.debug("Waiting for pod in {}: {}", ns, e.getMessage());
                }
            }
            sleep(POLL_MS);
        }
        throw new IllegalStateException("The console pod did not become ready in time");
    }

    private void awaitUnclaimed(ConsoleClient console, Instant deadline) {
        while (Instant.now().isBefore(deadline)) {
            if (console.isUnclaimed()) {
                return;
            }
            sleep(POLL_MS);
        }
        throw new IllegalStateException("The console did not answer in time");
    }

    private void awaitClaimed(ConsoleClient console, Instant deadline) {
        while (Instant.now().isBefore(deadline)) {
            if (console.isClaimed()) {
                return;
            }
            sleep(POLL_MS);
        }
        throw new IllegalStateException("The console did not report isSetup after the setup");
    }

    private void finish(ControllerRow c) {
        Db.update(Sql.CTL_WIPE_PASSWORD, c.id);
        Db.update(Sql.CTL_UPDATE_SETUP_STATE, "completed", c.id);
        Db.update(Sql.CTL_UPDATE_STATE, "active", c.id);
        Db.update(Sql.CTL_UPDATE_SEEN, Instant.now(), Instant.now(), c.id);
        if (c.backupUploadId != null) {
            staging.consume(c.backupUploadId);
        }
        Events.record(c.id, Events.SETUP_COMPLETED, "Setup completed");
    }

    /** Marks the setup failed, wipes the password and the staged backup. Never throws. */
    void fail(long controllerId, String why) {
        try {
            Db.update(Sql.CTL_WIPE_PASSWORD, controllerId);
            Db.update(Sql.CTL_UPDATE_SETUP_STATE, "failed", controllerId);
            Db.update(Sql.CTL_UPDATE_STATUS_DETAIL, why, controllerId);
            Events.record(controllerId, Events.SETUP_FAILED, why);
        } catch (RuntimeException e) {
            LOG.warn("Could not record the setup failure of controller {}", controllerId);
        }
    }

    private void detail(long id, String text) {
        Db.update(Sql.CTL_UPDATE_STATUS_DETAIL, text, id);
    }

    private static String password(ControllerRow c) {
        if (c.setupPasswordEnc == null) {
            throw new IllegalStateException("No setup password is stored");
        }
        return DBEncryptionUtil.decrypt(c.setupPasswordEnc);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted");
        }
    }
}
