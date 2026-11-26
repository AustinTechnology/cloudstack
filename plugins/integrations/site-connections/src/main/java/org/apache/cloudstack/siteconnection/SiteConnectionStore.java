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
package org.apache.cloudstack.siteconnection;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;

/** Plain JDBC access to the monitoring tables (state, samples, usage, schedules, maintenance). Times are UTC. */
public class SiteConnectionStore {

    /** Live state of one connection. */
    public static class State {
        public long connectionId;
        public String state = "Unknown";
        public String reason;
        public Date changed;
        public Boolean sessionConnected;
        public Date lastSessionCheck;
        public Date lastConnected;
        public String pingTarget;
        public Boolean pingOk;
        public Double pingRttMs;
        public int pingFailures;
        public Date lastPing;
        public Date lastPingOk;
        public boolean preferPing;
        public Date lastOutageCheck;
        public Date lastUsageCheck;
    }

    public static class Event {
        public long id;
        public long connectionId;
        public Date ts;
        public String type;
        public String description;
        public Long userId;
    }

    public static class Sample {
        public String metric;
        public Date ts;
        public Double value;
    }

    public static class Usage {
        public Date day;
        public Long download;
        public Long upload;
    }

    public static class Schedule {
        public long id;
        public String uuid;
        public long connectionId;
        public String action;
        public int intervalHours;
        public boolean enabled;
        public Date nextRun;
        public Date lastRun;
        public Long lastJobId;
        public Long userId;
        public Long accountId;
        public Date created;
    }

    public static class Maintenance {
        public long id;
        public String uuid;
        public long connectionId;
        public String externalKey;
        public String kind;
        public String title;
        public String summary;
        public String status;
        public Date start;
        public Date end;
        public Date notified;
        public Date lastSeen;
    }

    private interface Body<T> {
        T run(TransactionLegacy txn) throws SQLException;
    }

    private static <T> T db(Body<T> body) {
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            return body.run(txn);
        } catch (SQLException e) {
            throw new CloudRuntimeException("Site connection store: " + e.getMessage(), e);
        }
    }

    private static Calendar utc() {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    }

    private static Timestamp ts(Date d) {
        return d == null ? null : new Timestamp(d.getTime());
    }

    private static Date date(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col, utc());
        return t == null ? null : new Date(t.getTime());
    }

    private static Boolean bool(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v != 0;
    }

    private static void setBool(PreparedStatement ps, int i, Boolean b) throws SQLException {
        if (b == null) {
            ps.setNull(i, Types.TINYINT);
        } else {
            ps.setInt(i, b ? 1 : 0);
        }
    }

    private static void setDouble(PreparedStatement ps, int i, Double d) throws SQLException {
        if (d == null) {
            ps.setNull(i, Types.DOUBLE);
        } else {
            ps.setDouble(i, d);
        }
    }

    // ---------------------------------------------------------------- state

    public State getState(long connectionId) {
        Map<Long, State> m = states(List.of(connectionId));
        State s = m.get(connectionId);
        if (s == null) {
            s = new State();
            s.connectionId = connectionId;
        }
        return s;
    }

    public Map<Long, State> states(List<Long> connectionIds) {
        Map<Long, State> out = new HashMap<>();
        if (connectionIds.isEmpty()) {
            return out;
        }
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < connectionIds.size(); i++) {
            in.append(i == 0 ? "?" : ",?");
        }
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("SELECT * FROM site_connection_state WHERE connection_id IN (" + in + ")");
            for (int i = 0; i < connectionIds.size(); i++) {
                ps.setLong(i + 1, connectionIds.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    State s = new State();
                    s.connectionId = rs.getLong("connection_id");
                    s.state = rs.getString("state");
                    s.reason = rs.getString("state_reason");
                    s.changed = date(rs, "state_changed");
                    s.sessionConnected = bool(rs, "session_connected");
                    s.lastSessionCheck = date(rs, "last_session_check");
                    s.lastConnected = date(rs, "last_connected");
                    s.pingTarget = rs.getString("ping_target");
                    s.pingOk = bool(rs, "ping_ok");
                    double rtt = rs.getDouble("ping_rtt_ms");
                    s.pingRttMs = rs.wasNull() ? null : rtt;
                    s.pingFailures = rs.getInt("ping_failures");
                    s.lastPing = date(rs, "last_ping");
                    s.lastPingOk = date(rs, "last_ping_ok");
                    s.preferPing = rs.getInt("prefer_ping") != 0;
                    s.lastOutageCheck = date(rs, "last_outage_check");
                    s.lastUsageCheck = date(rs, "last_usage_check");
                    out.put(s.connectionId, s);
                }
            }
            return out;
        });
    }

    public void saveState(State s) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("INSERT INTO site_connection_state (connection_id, state, state_reason, state_changed, "
                    + "session_connected, last_session_check, last_connected, ping_target, ping_ok, ping_rtt_ms, ping_failures, last_ping, last_ping_ok, "
                    + "prefer_ping, last_outage_check, last_usage_check) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE "
                    + "state=VALUES(state), state_reason=VALUES(state_reason), state_changed=VALUES(state_changed), session_connected=VALUES(session_connected), "
                    + "last_session_check=VALUES(last_session_check), last_connected=VALUES(last_connected), ping_target=VALUES(ping_target), "
                    + "ping_ok=VALUES(ping_ok), ping_rtt_ms=VALUES(ping_rtt_ms), ping_failures=VALUES(ping_failures), last_ping=VALUES(last_ping), "
                    + "last_ping_ok=VALUES(last_ping_ok), prefer_ping=VALUES(prefer_ping), last_outage_check=VALUES(last_outage_check), "
                    + "last_usage_check=VALUES(last_usage_check)");
            int i = 1;
            ps.setLong(i++, s.connectionId);
            ps.setString(i++, s.state);
            ps.setString(i++, s.reason == null ? null : s.reason.length() > 500 ? s.reason.substring(0, 500) : s.reason);
            ps.setTimestamp(i++, ts(s.changed), utc());
            setBool(ps, i++, s.sessionConnected);
            ps.setTimestamp(i++, ts(s.lastSessionCheck), utc());
            ps.setTimestamp(i++, ts(s.lastConnected), utc());
            ps.setString(i++, s.pingTarget);
            setBool(ps, i++, s.pingOk);
            setDouble(ps, i++, s.pingRttMs);
            ps.setInt(i++, s.pingFailures);
            ps.setTimestamp(i++, ts(s.lastPing), utc());
            ps.setTimestamp(i++, ts(s.lastPingOk), utc());
            ps.setInt(i++, s.preferPing ? 1 : 0);
            ps.setTimestamp(i++, ts(s.lastOutageCheck), utc());
            ps.setTimestamp(i, ts(s.lastUsageCheck), utc());
            ps.executeUpdate();
            return null;
        });
    }

    // ---------------------------------------------------------------- history

    public void addEvent(long connectionId, String type, String description, Long userId) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("INSERT INTO site_connection_event (connection_id, ts, type, description, user_id) "
                    + "VALUES (?,UTC_TIMESTAMP(),?,?,?)");
            ps.setLong(1, connectionId);
            ps.setString(2, type);
            ps.setString(3, description == null ? "" : description.length() > 1000 ? description.substring(0, 1000) : description);
            ps.setObject(4, userId);
            ps.executeUpdate();
            return null;
        });
    }

    public List<Event> events(long connectionId, int limit) {
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("SELECT * FROM site_connection_event WHERE connection_id=? ORDER BY ts DESC, id DESC LIMIT ?");
            ps.setLong(1, connectionId);
            ps.setInt(2, limit);
            List<Event> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Event e = new Event();
                    e.id = rs.getLong("id");
                    e.connectionId = connectionId;
                    e.ts = date(rs, "ts");
                    e.type = rs.getString("type");
                    e.description = rs.getString("description");
                    long u = rs.getLong("user_id");
                    e.userId = rs.wasNull() ? null : u;
                    out.add(e);
                }
            }
            return out;
        });
    }

    // ---------------------------------------------------------------- samples

    public void addSamples(long connectionId, Date ts, Map<String, Double> values) {
        if (values.isEmpty()) {
            return;
        }
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("INSERT INTO site_connection_sample (connection_id, ts, metric, value) VALUES (?,?,?,?)");
            for (Map.Entry<String, Double> e : values.entrySet()) {
                ps.setLong(1, connectionId);
                ps.setTimestamp(2, ts(ts), utc());
                ps.setString(3, e.getKey());
                setDouble(ps, 4, e.getValue());
                ps.addBatch();
            }
            ps.executeBatch();
            return null;
        });
    }

    public List<Sample> samples(long connectionId, List<String> metrics, Date from, Date to) {
        StringBuilder sql = new StringBuilder("SELECT metric, ts, value FROM site_connection_sample WHERE connection_id=? AND ts>=? AND ts<=?");
        if (metrics != null && !metrics.isEmpty()) {
            sql.append(" AND metric IN (");
            for (int i = 0; i < metrics.size(); i++) {
                sql.append(i == 0 ? "?" : ",?");
            }
            sql.append(")");
        }
        sql.append(" ORDER BY ts LIMIT 20000");
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement(sql.toString());
            int i = 1;
            ps.setLong(i++, connectionId);
            ps.setTimestamp(i++, ts(from), utc());
            ps.setTimestamp(i++, ts(to), utc());
            if (metrics != null) {
                for (String m : metrics) {
                    ps.setString(i++, m);
                }
            }
            List<Sample> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Sample s = new Sample();
                    s.metric = rs.getString("metric");
                    s.ts = date(rs, "ts");
                    double v = rs.getDouble("value");
                    s.value = rs.wasNull() ? null : v;
                    out.add(s);
                }
            }
            return out;
        });
    }

    /** Latest value of each metric per connection (for the metrics endpoint). */
    public Map<Long, Map<String, Double>> latestSamples(Date since) {
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("SELECT s.connection_id, s.metric, s.value FROM site_connection_sample s "
                    + "JOIN (SELECT connection_id, metric, MAX(ts) mts FROM site_connection_sample WHERE ts>=? GROUP BY connection_id, metric) l "
                    + "ON s.connection_id=l.connection_id AND s.metric=l.metric AND s.ts=l.mts");
            ps.setTimestamp(1, ts(since), utc());
            Map<Long, Map<String, Double>> out = new HashMap<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    double v = rs.getDouble("value");
                    if (!rs.wasNull()) {
                        out.computeIfAbsent(rs.getLong("connection_id"), k -> new HashMap<>()).put(rs.getString("metric"), v);
                    }
                }
            }
            return out;
        });
    }

    public int purgeSamples(String metricPrefix, Date before) {
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("DELETE FROM site_connection_sample WHERE metric LIKE ? AND ts<? LIMIT 50000");
            ps.setString(1, metricPrefix + "%");
            ps.setTimestamp(2, ts(before), utc());
            return ps.executeUpdate();
        });
    }

    // ---------------------------------------------------------------- usage

    public void saveUsage(long connectionId, Date day, Long download, Long upload) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("INSERT INTO site_connection_usage (connection_id, day, download, upload) VALUES (?,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE download=VALUES(download), upload=VALUES(upload)");
            ps.setLong(1, connectionId);
            ps.setDate(2, new java.sql.Date(day.getTime()), utc());
            if (download == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, download);
            }
            if (upload == null) {
                ps.setNull(4, Types.BIGINT);
            } else {
                ps.setLong(4, upload);
            }
            ps.executeUpdate();
            return null;
        });
    }

    public List<Usage> usage(long connectionId, Date from, Date to) {
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("SELECT day, download, upload FROM site_connection_usage WHERE connection_id=? AND day>=? AND day<=? ORDER BY day");
            ps.setLong(1, connectionId);
            ps.setDate(2, new java.sql.Date(from.getTime()), utc());
            ps.setDate(3, new java.sql.Date(to.getTime()), utc());
            List<Usage> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Usage u = new Usage();
                    u.day = rs.getDate("day", utc());
                    long d = rs.getLong("download");
                    u.download = rs.wasNull() ? null : d;
                    long up = rs.getLong("upload");
                    u.upload = rs.wasNull() ? null : up;
                    out.add(u);
                }
            }
            return out;
        });
    }

    // ---------------------------------------------------------------- schedules

    private static Schedule schedule(ResultSet rs) throws SQLException {
        Schedule s = new Schedule();
        s.id = rs.getLong("id");
        s.uuid = rs.getString("uuid");
        s.connectionId = rs.getLong("connection_id");
        s.action = rs.getString("action");
        s.intervalHours = rs.getInt("interval_hours");
        s.enabled = rs.getInt("enabled") != 0;
        s.nextRun = date(rs, "next_run");
        s.lastRun = date(rs, "last_run");
        long j = rs.getLong("last_job_id");
        s.lastJobId = rs.wasNull() ? null : j;
        long u = rs.getLong("user_id");
        s.userId = rs.wasNull() ? null : u;
        long a = rs.getLong("account_id");
        s.accountId = rs.wasNull() ? null : a;
        s.created = date(rs, "created");
        return s;
    }

    private List<Schedule> querySchedules(String where, Object... args) {
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("SELECT * FROM site_connection_schedule WHERE removed IS NULL AND " + where + " ORDER BY next_run");
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Date) {
                    ps.setTimestamp(i + 1, ts((Date) args[i]), utc());
                } else {
                    ps.setObject(i + 1, args[i]);
                }
            }
            List<Schedule> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(schedule(rs));
                }
            }
            return out;
        });
    }

    public List<Schedule> schedules(long connectionId) {
        return querySchedules("connection_id=?", connectionId);
    }

    public List<Schedule> dueSchedules(Date now) {
        return querySchedules("enabled=1 AND next_run<=?", now);
    }

    public Schedule scheduleByUuid(String uuid) {
        List<Schedule> l = querySchedules("uuid=?", uuid);
        return l.isEmpty() ? null : l.get(0);
    }

    public Schedule createSchedule(long connectionId, String action, int intervalHours, Date nextRun, Long userId, Long accountId) {
        String uuid = UUID.randomUUID().toString();
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("INSERT INTO site_connection_schedule (uuid, connection_id, action, interval_hours, enabled, "
                    + "next_run, user_id, account_id, created) VALUES (?,?,?,?,1,?,?,?,UTC_TIMESTAMP())");
            ps.setString(1, uuid);
            ps.setLong(2, connectionId);
            ps.setString(3, action);
            ps.setInt(4, intervalHours);
            ps.setTimestamp(5, ts(nextRun), utc());
            ps.setObject(6, userId);
            ps.setObject(7, accountId);
            ps.executeUpdate();
            return null;
        });
        return scheduleByUuid(uuid);
    }

    public void updateSchedule(Schedule s) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("UPDATE site_connection_schedule SET interval_hours=?, enabled=?, next_run=?, last_run=?, "
                    + "last_job_id=? WHERE id=?");
            ps.setInt(1, s.intervalHours);
            ps.setInt(2, s.enabled ? 1 : 0);
            ps.setTimestamp(3, ts(s.nextRun), utc());
            ps.setTimestamp(4, ts(s.lastRun), utc());
            ps.setObject(5, s.lastJobId);
            ps.setLong(6, s.id);
            ps.executeUpdate();
            return null;
        });
    }

    public void removeSchedule(long id) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("UPDATE site_connection_schedule SET removed=UTC_TIMESTAMP() WHERE id=?");
            ps.setLong(1, id);
            ps.executeUpdate();
            return null;
        });
    }

    // ---------------------------------------------------------------- maintenance

    /** Inserts or refreshes a carrier outage; returns true when it was not seen before. */
    public boolean upsertMaintenance(Maintenance m) {
        return db(txn -> {
            PreparedStatement sel = txn.prepareAutoCloseStatement("SELECT id FROM site_connection_maintenance WHERE connection_id=? AND external_key=?");
            sel.setLong(1, m.connectionId);
            sel.setString(2, m.externalKey);
            Long id = null;
            try (ResultSet rs = sel.executeQuery()) {
                if (rs.next()) {
                    id = rs.getLong(1);
                }
            }
            if (id == null) {
                PreparedStatement ps = txn.prepareAutoCloseStatement("INSERT INTO site_connection_maintenance (uuid, connection_id, external_key, kind, title, "
                        + "summary, status, start_time, end_time, last_seen, created) VALUES (?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(),UTC_TIMESTAMP())");
                ps.setString(1, UUID.randomUUID().toString());
                ps.setLong(2, m.connectionId);
                ps.setString(3, m.externalKey);
                ps.setString(4, m.kind);
                ps.setString(5, m.title);
                ps.setString(6, m.summary);
                ps.setString(7, m.status);
                ps.setTimestamp(8, ts(m.start), utc());
                ps.setTimestamp(9, ts(m.end), utc());
                ps.executeUpdate();
                return true;
            }
            PreparedStatement ps = txn.prepareAutoCloseStatement("UPDATE site_connection_maintenance SET kind=?, title=?, summary=?, status=?, start_time=?, "
                    + "end_time=?, last_seen=UTC_TIMESTAMP(), removed=NULL WHERE id=?");
            ps.setString(1, m.kind);
            ps.setString(2, m.title);
            ps.setString(3, m.summary);
            ps.setString(4, m.status);
            ps.setTimestamp(5, ts(m.start), utc());
            ps.setTimestamp(6, ts(m.end), utc());
            ps.setLong(7, id);
            ps.executeUpdate();
            return false;
        });
    }

    /** Marks entries of a connection not seen in the latest carrier read as removed. */
    public void retireMaintenance(long connectionId, Date seenBefore) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("UPDATE site_connection_maintenance SET removed=UTC_TIMESTAMP() WHERE connection_id=? "
                    + "AND removed IS NULL AND last_seen<?");
            ps.setLong(1, connectionId);
            ps.setTimestamp(2, ts(seenBefore), utc());
            ps.executeUpdate();
            return null;
        });
    }

    public List<Maintenance> maintenance(Long connectionId, Date endAfter, boolean includeRemoved) {
        StringBuilder sql = new StringBuilder("SELECT * FROM site_connection_maintenance WHERE (end_time IS NULL OR end_time>=?)");
        if (connectionId != null) {
            sql.append(" AND connection_id=?");
        }
        if (!includeRemoved) {
            sql.append(" AND removed IS NULL");
        }
        sql.append(" ORDER BY start_time");
        return db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement(sql.toString());
            ps.setTimestamp(1, ts(endAfter), utc());
            if (connectionId != null) {
                ps.setLong(2, connectionId);
            }
            List<Maintenance> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Maintenance m = new Maintenance();
                    m.id = rs.getLong("id");
                    m.uuid = rs.getString("uuid");
                    m.connectionId = rs.getLong("connection_id");
                    m.externalKey = rs.getString("external_key");
                    m.kind = rs.getString("kind");
                    m.title = rs.getString("title");
                    m.summary = rs.getString("summary");
                    m.status = rs.getString("status");
                    m.start = date(rs, "start_time");
                    m.end = date(rs, "end_time");
                    m.notified = date(rs, "notified");
                    m.lastSeen = date(rs, "last_seen");
                    out.add(m);
                }
            }
            return out;
        });
    }

    public void markNotified(long maintenanceId) {
        db(txn -> {
            PreparedStatement ps = txn.prepareAutoCloseStatement("UPDATE site_connection_maintenance SET notified=UTC_TIMESTAMP() WHERE id=?");
            ps.setLong(1, maintenanceId);
            ps.executeUpdate();
            return null;
        });
    }
}
