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

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;
import org.apache.commons.lang3.StringUtils;

/** Plain JDBC for the snapshot tables, in the style of the core stores. Every statement is qualified with the {@code cloud} schema. */
public class SnapshotStore {
    private static final String SNAPSHOT_COLUMNS = "id, uuid, server_id, gmt_token, kind, state, description, user_id, created";
    /** Removed rows older than this many days are deleted by {@link #purgeRemoved}; the schedule only looks back a week for its last attempt. */
    static final int PURGE_DAYS = 14;

    /** A file server that may need a scheduled snapshot: its policy (null when it has none stored) and when it was created. */
    public static class Candidate {
        public long serverId;
        public long sharedFsId;
        public Instant serverCreated;
        public SnapshotPolicy policy;
    }

    // ---- snapshots

    public FileSnapshot insert(long serverId, String token, String kind, String description, Long userId) {
        FileSnapshot s = new FileSnapshot();
        s.uuid = UUID.randomUUID().toString();
        s.serverId = serverId;
        s.token = token;
        s.kind = kind;
        s.state = FileSnapshot.CREATING;
        s.description = description;
        s.userId = userId;
        s.created = Instant.now();
        s.id = FileSharesDb.insert("INSERT INTO cloud.fileshare_snapshot (uuid, server_id, gmt_token, kind, state, description, user_id, created) VALUES (?,?,?,?,?,?,?,?)",
                s.uuid, serverId, token, kind, FileSnapshot.CREATING, description, userId, s.created);
        return s;
    }

    public FileSnapshot findByUuid(String uuid) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT " + SNAPSHOT_COLUMNS + " FROM cloud.fileshare_snapshot WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : of(r);
    }

    public FileSnapshot findById(long id) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT " + SNAPSHOT_COLUMNS + " FROM cloud.fileshare_snapshot WHERE id = ? AND removed IS NULL", id);
        return r == null ? null : of(r);
    }

    public List<FileSnapshot> list(long serverId, String uuid, String kind, long offset, long limit) {
        List<Object> params = new ArrayList<>();
        String where = where(serverId, uuid, kind, params);
        params.add(limit);
        params.add(offset);
        List<FileSnapshot> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT " + SNAPSHOT_COLUMNS + " FROM cloud.fileshare_snapshot WHERE " + where + " ORDER BY created DESC, id DESC LIMIT ? OFFSET ?",
                params.toArray())) {
            out.add(of(r));
        }
        return out;
    }

    public long count(long serverId, String uuid, String kind) {
        List<Object> params = new ArrayList<>();
        String where = where(serverId, uuid, kind, params);
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_snapshot WHERE " + where, params.toArray());
        return r == null ? 0 : r.lng("n", 0);
    }

    private static String where(long serverId, String uuid, String kind, List<Object> params) {
        StringBuilder w = new StringBuilder("server_id = ? AND removed IS NULL");
        params.add(serverId);
        if (StringUtils.isNotBlank(uuid)) {
            w.append(" AND uuid = ?");
            params.add(uuid);
        }
        if (StringUtils.isNotBlank(kind)) {
            w.append(" AND kind = ?");
            params.add(kind);
        }
        return w.toString();
    }

    /** Snapshots that exist or may exist in the guest (creating, ready, deleting): they count against the per-volume limit. */
    public long countLive(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_snapshot WHERE server_id = ? AND removed IS NULL AND state <> 'failed'", serverId);
        return r == null ? 0 : r.lng("n", 0);
    }

    public void setState(long id, String state) {
        FileSharesDb.update("UPDATE cloud.fileshare_snapshot SET state = ? WHERE id = ?", state, id);
    }

    public void remove(long id) {
        FileSharesDb.update("UPDATE cloud.fileshare_snapshot SET removed = ? WHERE id = ? AND removed IS NULL", Instant.now(), id);
    }

    /** After a success: the failed attempts of the server no longer count as consecutive failures. */
    public void clearFailed(long serverId) {
        FileSharesDb.update("UPDATE cloud.fileshare_snapshot SET removed = ? WHERE server_id = ? AND state = 'failed' AND removed IS NULL", Instant.now(), serverId);
    }

    public long consecutiveScheduledFailures(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_snapshot WHERE server_id = ? AND kind = 'scheduled' AND state = 'failed' AND removed IS NULL",
                serverId);
        return r == null ? 0 : r.lng("n", 0);
    }

    /** Ready scheduled snapshots, the input of the pruner. */
    public List<FileSnapshot> readyScheduled(long serverId) {
        return query("SELECT " + SNAPSHOT_COLUMNS + " FROM cloud.fileshare_snapshot WHERE server_id = ? AND kind = 'scheduled' AND state = 'ready' AND removed IS NULL", serverId);
    }

    /** Snapshots whose deletion was started and not finished. They are retried by every prune. */
    public List<FileSnapshot> deleting(long serverId) {
        return query("SELECT " + SNAPSHOT_COLUMNS + " FROM cloud.fileshare_snapshot WHERE server_id = ? AND state = 'deleting' AND removed IS NULL", serverId);
    }

    /** A create that was interrupted (the management server stopped) never finishes: after {@code olderThan} it counts as failed. */
    public int failStaleCreating(Instant olderThan) {
        return FileSharesDb.update("UPDATE cloud.fileshare_snapshot SET state = 'failed' WHERE state = 'creating' AND created < ? AND removed IS NULL", olderThan);
    }

    public Instant lastSuccess(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT MAX(created) AS last_created FROM cloud.fileshare_snapshot WHERE server_id = ? AND state = 'ready' AND removed IS NULL", serverId);
        return r == null ? null : r.instant("last_created");
    }

    /** The last scheduled attempt of every server, including failed and removed ones: one attempt is made per slot. */
    public Map<Long, Instant> lastScheduledAttempts() {
        Map<Long, Instant> out = new HashMap<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT server_id, MAX(created) AS last_created FROM cloud.fileshare_snapshot WHERE kind = 'scheduled' GROUP BY server_id")) {
            out.put(r.lng("server_id", 0), r.instant("last_created"));
        }
        return out;
    }

    public int purgeRemoved() {
        return FileSharesDb.update("DELETE FROM cloud.fileshare_snapshot WHERE removed IS NOT NULL AND removed < ?", Instant.now().minus(PURGE_DAYS, ChronoUnit.DAYS));
    }

    private static List<FileSnapshot> query(String sql, Object... params) {
        List<FileSnapshot> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query(sql, params)) {
            out.add(of(r));
        }
        return out;
    }

    private static FileSnapshot of(FileSharesDb.Row r) {
        FileSnapshot s = new FileSnapshot();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.serverId = r.lng("server_id", 0);
        s.token = r.str("gmt_token");
        s.kind = r.str("kind");
        s.state = r.str("state");
        s.description = r.str("description");
        s.userId = r.lng("user_id");
        s.created = r.instant("created");
        return s;
    }

    // ---- policy

    /** The stored policy of a server, or the default one when there is none. */
    public SnapshotPolicy policy(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT server_id, schedule, hours_csv, days_csv, timezone, keep_hourly, keep_daily, keep_weekly FROM cloud.fileshare_snapshot_policy WHERE server_id = ?",
                serverId);
        return r == null ? SnapshotPolicy.defaults() : policyOf(r);
    }

    /** Inserts the row of a server if it has none (a concurrent second insert is ignored) and then sets every column. */
    public void savePolicy(long serverId, SnapshotPolicy p, Long userId) {
        Instant now = Instant.now();
        FileSharesDb.update("INSERT IGNORE INTO cloud.fileshare_snapshot_policy (uuid, server_id, schedule, updated) VALUES (?,?,?,?)", UUID.randomUUID().toString(), serverId, p.schedule, now);
        FileSharesDb.update("UPDATE cloud.fileshare_snapshot_policy SET schedule = ?, hours_csv = ?, days_csv = ?, timezone = ?, keep_hourly = ?, keep_daily = ?, keep_weekly = ?, "
                + "user_id = ?, updated = ? WHERE server_id = ?", p.schedule, p.hoursCsv(), p.daysCsv(), p.timezone, p.keepHourly, p.keepDaily, p.keepWeekly, userId, now, serverId);
    }

    /** Every live, ready file server with its policy; a server without a stored row carries the default policy. */
    public List<Candidate> candidates() {
        List<Candidate> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT fs.id AS id, fs.sharedfs_id AS sharedfs_id, fs.created AS fs_created, p.server_id, p.schedule, p.hours_csv, p.days_csv, "
                + "p.timezone, p.keep_hourly, p.keep_daily, p.keep_weekly FROM cloud.fileshare_server fs JOIN cloud.shared_filesystem sf ON sf.id = fs.sharedfs_id "
                + "LEFT JOIN cloud.fileshare_snapshot_policy p ON p.server_id = fs.id WHERE fs.removed IS NULL AND sf.removed IS NULL AND sf.state = 'Ready'")) {
            Candidate c = new Candidate();
            c.serverId = r.lng("id", 0);
            c.sharedFsId = r.lng("sharedfs_id", 0);
            c.serverCreated = r.instant("fs_created");
            c.policy = r.get("server_id") == null ? SnapshotPolicy.defaults() : policyOf(r);
            out.add(c);
        }
        return out;
    }

    private static SnapshotPolicy policyOf(FileSharesDb.Row r) {
        String hours = r.str("hours_csv");
        String days = r.str("days_csv");
        return new SnapshotPolicy(r.str("schedule"), hours == null ? new ArrayList<>() : SnapshotPolicy.parseHours(hours),
                days == null ? java.util.EnumSet.noneOf(DayOfWeek.class) : SnapshotPolicy.parseDays(days), r.str("timezone"), r.integer("keep_hourly", 0), r.integer("keep_daily", 0),
                r.integer("keep_weekly", 0), true);
    }

    // ---- the shares lane's table, read only

    /** A share as the restore needs it. */
    public static class ShareRef {
        public long id;
        public String uuid;
        public long serverId;
        public String name;
        public String state;
    }

    /** Reads {@code fileshare_share} (owned by the shares lane). Null when there is no such live share. */
    public ShareRef findShare(String uuid) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT id, uuid, server_id, name, state FROM cloud.fileshare_share WHERE uuid = ? AND removed IS NULL", uuid);
        if (r == null) {
            return null;
        }
        ShareRef s = new ShareRef();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.serverId = r.lng("server_id", 0);
        s.name = r.str("name");
        s.state = r.str("state");
        return s;
    }
}
