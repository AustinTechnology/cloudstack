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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAlerts;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesConfig;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Everything that touches the guest for snapshots: take, delete, prune and restore, each as one file server job (serialised per server by the core
 * agent). It keeps the rows of {@code fileshare_snapshot} in step with what happened, writes History and raises alert 127 for failing schedules. It
 * knows nothing of API callers or of time: the manager passes the clock in.
 */
public class SnapshotEngine {
    private static final Logger LOG = LogManager.getLogger(SnapshotEngine.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter FOLDER = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    /** Windows VSS allows 64 shadow copies per volume; the same limit is applied to every flavour. */
    public static final int MAX_LIVE = 64;
    /** Consecutive failed scheduled snapshots that raise an alert (DESIGN 9.4). */
    public static final int ALERT_AFTER_FAILURES = 2;
    static final int MAX_PATH = 1024;

    @Inject
    private SnapshotStore store;
    @Inject
    private FileServerAgent agent;
    @Inject
    private HistoryStore history;
    @Inject
    private FileSharesAlerts alerts;

    private final SnapshotCommands defaultCommands = new AgentCliSnapshotCommands();

    /** The outcome of a restore. */
    public static class Restored {
        public final String folder;
        public final String detail;

        Restored(String folder, String detail) {
            this.folder = folder;
            this.detail = detail;
        }
    }

    SnapshotCommands commands(FileServer s) {
        FileServerFlavor f = agent.requireFlavor(s);
        return f instanceof SnapshotCommands ? (SnapshotCommands) f : defaultCommands;
    }

    private static String json(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        try {
            return MAPPER.writeValueAsString(m);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return "{}";
        }
    }

    private static JsonNode parse(String out, String what) {
        try {
            JsonNode n = MAPPER.readTree(out == null ? "" : out.trim());
            if (n != null && n.isObject()) {
                return n;
            }
        } catch (java.io.IOException e) {
            // reported below
        }
        throw new CloudRuntimeException("The file server agent returned something unexpected for " + what + ": " + StringUtils.abbreviate(StringUtils.defaultString(out), 200));
    }

    // ---- create

    /**
     * Takes a snapshot of every share and records it. Returns the snapshot, or null when the server has no share yet and the snapshot is scheduled
     * (nothing to protect, nothing recorded). A manual snapshot of a server without shares is refused. A failure marks the row failed and rethrows.
     */
    public FileSnapshot create(FileServer s, long vmId, String kind, String description, Long userId, Instant now) {
        if (store.countLive(s.id) >= MAX_LIVE) {
            throw new CloudRuntimeException("The file server already holds " + MAX_LIVE + " snapshots, delete some first");
        }
        String token = SnapshotSchedule.token(now.truncatedTo(ChronoUnit.SECONDS));
        FileSnapshot snap = store.insert(s.id, token, kind, StringUtils.abbreviate(description, 255), userId);
        SnapshotCommands cmds = commands(s);
        List<String> shares;
        try {
            String result = agent.run(s.id, "snapshot-create", json("token", token, "kind", kind), userId, null, job -> {
                if (FileSnapshot.SCHEDULED.equals(kind)) {
                    agent.requireGuestAgent(vmId);
                } else {
                    agent.waitForGuestAgent(vmId);
                }
                return agent.execute(vmId, cmds.create(token));
            });
            shares = sharesOf(parse(result, "the snapshot"));
        } catch (RuntimeException e) {
            fail(s, snap, e);
            throw e;
        }
        if (shares.isEmpty()) {
            store.remove(snap.id);
            if (FileSnapshot.MANUAL.equals(kind)) {
                throw new CloudRuntimeException("The file server has no shares yet, so there is nothing to snapshot");
            }
            return null;
        }
        store.setState(snap.id, FileSnapshot.READY);
        snap.state = FileSnapshot.READY;
        store.clearFailed(s.id);
        history.record(s.id, null, "SNAPSHOT.CREATE", "Snapshot " + token + " (" + kind + ") taken of " + shares.size() + " share" + (shares.size() == 1 ? "" : "s"), userId);
        if (FileSnapshot.SCHEDULED.equals(kind)) {
            alerts.raiseOnTransition(alertKey(s), FileSharesAlerts.State.OK, alertSubject(s), "Scheduled snapshots work again");
        }
        return snap;
    }

    private static List<String> sharesOf(JsonNode n) {
        List<String> out = new ArrayList<>();
        JsonNode shares = n.get("shares");
        if (shares == null || !shares.isArray()) {
            throw new CloudRuntimeException("The file server agent did not say which shares it snapshotted");
        }
        for (JsonNode x : shares) {
            out.add(x.asText());
        }
        return out;
    }

    private static String alertKey(FileServer s) {
        return "snapshot:" + s.uuid;
    }

    private static String alertSubject(FileServer s) {
        return "File server " + s.hostname + ": scheduled snapshots are failing";
    }

    private void fail(FileServer s, FileSnapshot snap, RuntimeException e) {
        store.setState(snap.id, FileSnapshot.FAILED);
        history.record(s.id, null, "SNAPSHOT.FAILED", "Snapshot " + snap.token + " (" + snap.kind + ") failed: " + e.getMessage(), snap.userId);
        if (FileSnapshot.MANUAL.equals(snap.kind)) {
            store.remove(snap.id);
            return;
        }
        long failures = store.consecutiveScheduledFailures(s.id);
        alerts.raiseOnTransition(alertKey(s), failures >= ALERT_AFTER_FAILURES ? FileSharesAlerts.State.PROBLEM : FileSharesAlerts.State.OK,
                alertSubject(s), failures + " scheduled snapshot(s) in a row failed, the last one with: " + e.getMessage());
    }

    /** A scheduled run: take the snapshot, then prune. Never throws; failures are in History and in the alert. */
    public void runScheduled(FileServer s, long vmId, SnapshotPolicy policy, int maxKeep, Instant now) {
        try {
            FileSnapshot taken = create(s, vmId, FileSnapshot.SCHEDULED, null, null, now);
            if (taken == null) {
                return;
            }
        } catch (RuntimeException e) {
            LOG.warn("Scheduled snapshot of file server {} failed: {}", s.uuid, e.getMessage());
            return;
        }
        pruneQuietly(s, vmId, policy, maxKeep, null);
    }

    // ---- delete and prune

    /** Deletes one snapshot in the guest and then its row. On a failure the row stays in state deleting and the next prune retries it. */
    public void delete(FileServer s, long vmId, FileSnapshot snap, Long userId) {
        store.setState(snap.id, FileSnapshot.DELETING);
        SnapshotCommands cmds = commands(s);
        agent.run(s.id, "snapshot-delete", json("token", snap.token), userId, null, job -> {
            agent.waitForGuestAgent(vmId);
            return agent.execute(vmId, cmds.delete(snap.token));
        });
        store.remove(snap.id);
        history.record(s.id, null, "SNAPSHOT.DELETE", "Snapshot " + snap.token + " (" + snap.kind + ") deleted", userId);
    }

    /** Selects what the policy no longer keeps. Visible for tests. */
    List<FileSnapshot> selectForPrune(long serverId, SnapshotPolicy policy, int maxKeep) {
        List<FileSnapshot> ready = store.readyScheduled(serverId);
        List<Retention.Item> items = new ArrayList<>();
        for (FileSnapshot r : ready) {
            items.add(new Retention.Item(r.token, r.time()));
        }
        Set<String> drop = new LinkedHashSet<>(Retention.toDelete(items, policy, maxKeep));
        List<FileSnapshot> out = new ArrayList<>(store.deleting(serverId));
        for (FileSnapshot r : ready) {
            if (drop.contains(r.token)) {
                out.add(r);
            }
        }
        return out;
    }

    /**
     * Applies the retention of the policy (and finishes deletions that failed earlier) in one job. Rows are soft-removed one by one as the guest
     * confirms, so a failure half-way leaves a consistent state. Manual snapshots are never touched. Returns the number deleted.
     */
    public int prune(FileServer s, long vmId, SnapshotPolicy policy, int maxKeep, Long userId) {
        List<FileSnapshot> victims = selectForPrune(s.id, policy, maxKeep);
        if (victims.isEmpty()) {
            return 0;
        }
        SnapshotCommands cmds = commands(s);
        List<String> tokens = new ArrayList<>();
        for (FileSnapshot v : victims) {
            store.setState(v.id, FileSnapshot.DELETING);
            tokens.add(v.token);
        }
        final int[] deleted = {0};
        try {
            agent.run(s.id, "snapshot-prune", json("tokens", tokens), userId, null, job -> {
                agent.waitForGuestAgent(vmId);
                List<String> failed = new ArrayList<>();
                for (FileSnapshot v : victims) {
                    try {
                        agent.execute(vmId, cmds.delete(v.token));
                        store.remove(v.id);
                        deleted[0]++;
                    } catch (GuestAgentChannel.GuestAgentException e) {
                        failed.add(v.token + ": " + e.getMessage());
                    }
                }
                if (!failed.isEmpty()) {
                    throw new GuestAgentChannel.GuestAgentException("Could not delete " + failed.size() + " snapshot(s): " + String.join("; ", failed));
                }
                return json("deleted", tokens);
            });
        } catch (RuntimeException e) {
            history.record(s.id, null, "SNAPSHOT.PRUNE.FAILED", e.getMessage(), userId);
            throw e;
        }
        history.record(s.id, null, "SNAPSHOT.PRUNE", "Removed " + deleted[0] + " old scheduled snapshot" + (deleted[0] == 1 ? "" : "s") + " (" + String.join(", ", tokens) + ")", userId);
        return deleted[0];
    }

    public void pruneQuietly(FileServer s, long vmId, SnapshotPolicy policy, int maxKeep, Long userId) {
        try {
            prune(s, vmId, policy, maxKeep, userId);
        } catch (RuntimeException e) {
            LOG.warn("Pruning the snapshots of file server {} failed: {}", s.uuid, e.getMessage());
        }
    }

    // ---- restore

    /**
     * Normalises the folder a customer wants restored: Windows or Unix separators, no leading or trailing separator, no {@code .} or {@code ..}, no
     * control characters, at most {@value #MAX_PATH} characters. Blank means the whole share (returns null). Throws IllegalArgumentException otherwise.
     */
    public static String normalisePath(String path) {
        if (StringUtils.isBlank(path)) {
            return null;
        }
        if (path.length() > MAX_PATH) {
            throw new IllegalArgumentException("The path is too long");
        }
        List<String> parts = new ArrayList<>();
        for (String seg : path.replace('\\', '/').split("/")) {
            String t = seg.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (".".equals(t) || "..".equals(t)) {
                throw new IllegalArgumentException("The path must not contain . or .. segments");
            }
            for (int i = 0; i < t.length(); i++) {
                if (t.charAt(i) < 0x20 || t.charAt(i) == 0x7f) {
                    throw new IllegalArgumentException("The path contains a control character");
                }
            }
            parts.add(t);
        }
        return parts.isEmpty() ? null : String.join("/", parts);
    }

    /** The new folder a restore writes into, in the policy's time zone (AWST by default): {@code Restored-YYYYMMDD-HHMMSS}. */
    public static String restoreFolder(Instant now, ZoneId zone) {
        return "Restored-" + FOLDER.format(now.atZone(zone));
    }

    /** Copies a share, or a folder of it, out of a snapshot into a new folder. Non-destructive: the guest refuses to overwrite and writes nowhere else. */
    public Restored restore(FileServer s, long vmId, SnapshotStore.ShareRef share, FileSnapshot snap, String relativePath, ZoneId zone, Long userId, Instant now) {
        String dest = restoreFolder(now, zone);
        SnapshotCommands cmds = commands(s);
        int timeout = FileSharesConfig.RestoreTimeout.value();
        String what = share.name + (relativePath == null ? "" : "/" + relativePath);
        String result;
        try {
            result = agent.run(s.id, FileSharesConfig.RESTORE_JOB_KIND, json("share", share.name, "token", snap.token, "path", relativePath, "dest", dest), userId, null, job -> {
                agent.waitForGuestAgent(vmId);
                return agent.execute(vmId, cmds.restore(share.name, snap.token, relativePath, dest, timeout));
            });
        } catch (RuntimeException e) {
            String hint = StringUtils.containsIgnoreCase(e.getMessage(), "timed out") ? " The copy may still be running in the guest, check the share for the " + dest + " folder." : "";
            history.record(s.id, share.id, "SNAPSHOT.RESTORE.FAILED", "Restoring " + what + " from " + snap.token + " failed: " + e.getMessage() + hint, userId);
            throw e;
        }
        String detail = StringUtils.abbreviate(StringUtils.defaultString(result).trim(), 500);
        history.record(s.id, share.id, "SNAPSHOT.RESTORE", "Copied " + what + " from snapshot " + snap.token + " into " + dest, userId);
        return new Restored(dest, detail);
    }
}
