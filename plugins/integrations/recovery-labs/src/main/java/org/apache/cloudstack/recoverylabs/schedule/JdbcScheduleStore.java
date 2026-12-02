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
package org.apache.cloudstack.recoverylabs.schedule;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;

/** {@link ScheduleStore} over {@link RlDb}. Each statement is a {@code Q_} constant so tools/sql_audit_schedule.py can EXPLAIN it. */
public class JdbcScheduleStore implements ScheduleStore {
    static final String Q_ALL = "SELECT * FROM cloud.rl_schedule ORDER BY id";
    static final String Q_ONE = "SELECT * FROM cloud.rl_schedule WHERE id = ?";
    static final String Q_BY_UUID = "SELECT * FROM cloud.rl_schedule WHERE uuid = ?";
    static final String Q_INSERT = "INSERT INTO cloud.rl_schedule (uuid, job_id, cron, window_end_minutes, state, next_fire, created_by, created) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
    static final String Q_EDIT = "UPDATE cloud.rl_schedule SET cron = ?, window_end_minutes = ?, state = ?, next_fire = ? WHERE id = ?";
    static final String Q_DELETE = "DELETE FROM cloud.rl_schedule WHERE id = ?";
    static final String Q_DUE = "SELECT * FROM cloud.rl_schedule WHERE state = 'Active' AND next_fire IS NOT NULL AND next_fire <= ? ORDER BY next_fire, id";
    static final String Q_PENDING = "SELECT * FROM cloud.rl_schedule WHERE pending = 1 ORDER BY id";
    static final String Q_CLAIM = "UPDATE cloud.rl_schedule SET next_fire = ?, last_fire = ? WHERE id = ? AND state = 'Active' AND next_fire = ?";
    static final String Q_SET_RUN = "UPDATE cloud.rl_schedule SET last_run_id = ?, pending = 1 WHERE id = ?";
    static final String Q_SETTLE = "UPDATE cloud.rl_schedule SET pending = 0, no_capacity_skips = ? WHERE id = ? AND pending = 1 AND last_run_id = ?";

    private static Instant secs(Instant i) {
        return i == null ? null : i.truncatedTo(ChronoUnit.SECONDS);
    }

    private static Schedule schedule(Row r) {
        Schedule s = new Schedule();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.jobId = r.lng("job_id", 0);
        s.cron = r.str("cron");
        s.windowEndMinutes = r.integer("window_end_minutes", 120);
        s.state = r.str("state");
        s.nextFire = r.instant("next_fire");
        s.lastFire = r.instant("last_fire");
        s.lastRunId = r.lng("last_run_id");
        s.pending = r.bool("pending");
        s.noCapacitySkips = r.integer("no_capacity_skips", 0);
        s.createdBy = r.lng("created_by");
        s.created = r.instant("created");
        return s;
    }

    private static List<Schedule> schedules(List<Row> rows) {
        List<Schedule> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(schedule(r));
        }
        return out;
    }

    @Override
    public List<Schedule> list() {
        return schedules(RlDb.query(Q_ALL));
    }

    @Override
    public Schedule find(long id) {
        Row r = RlDb.queryOne(Q_ONE, id);
        return r == null ? null : schedule(r);
    }

    @Override
    public Schedule findByUuid(String uuid) {
        Row r = RlDb.queryOne(Q_BY_UUID, uuid);
        return r == null ? null : schedule(r);
    }

    @Override
    public long insert(Schedule s) {
        s.uuid = UUID.randomUUID().toString();
        s.created = secs(Instant.now());
        s.id = RlDb.insert(Q_INSERT, s.uuid, s.jobId, s.cron, s.windowEndMinutes, s.state, secs(s.nextFire), s.createdBy, s.created);
        return s.id;
    }

    @Override
    public void saveEdit(Schedule s) {
        RlDb.update(Q_EDIT, s.cron, s.windowEndMinutes, s.state, secs(s.nextFire), s.id);
    }

    @Override
    public void delete(long id) {
        RlDb.update(Q_DELETE, id);
    }

    @Override
    public List<Schedule> due(Instant now) {
        return schedules(RlDb.query(Q_DUE, secs(now)));
    }

    @Override
    public List<Schedule> pending() {
        return schedules(RlDb.query(Q_PENDING));
    }

    @Override
    public boolean claimFire(long id, Instant expectedNext, Instant newNext, Instant fired) {
        return RlDb.update(Q_CLAIM, secs(newNext), secs(fired), id, secs(expectedNext)) == 1;
    }

    @Override
    public void setRun(long id, long runId) {
        RlDb.update(Q_SET_RUN, runId, id);
    }

    @Override
    public boolean settlePending(long id, long runId, int noCapacitySkips) {
        return RlDb.update(Q_SETTLE, noCapacitySkips, id, runId) == 1;
    }
}
