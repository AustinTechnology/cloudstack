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
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/** An in-memory {@link ScheduleStore} with the compare-and-set semantics of the SQL. Rows are copied on the way in and out, as a database does. */
public class MemScheduleStore implements ScheduleStore {
    private final TreeMap<Long, Schedule> rows = new TreeMap<>();
    private long seq = 0;

    private static Schedule copy(Schedule s) {
        Schedule c = new Schedule();
        c.id = s.id;
        c.uuid = s.uuid;
        c.jobId = s.jobId;
        c.cron = s.cron;
        c.windowEndMinutes = s.windowEndMinutes;
        c.state = s.state;
        c.nextFire = s.nextFire;
        c.lastFire = s.lastFire;
        c.lastRunId = s.lastRunId;
        c.pending = s.pending;
        c.noCapacitySkips = s.noCapacitySkips;
        c.createdBy = s.createdBy;
        c.created = s.created;
        return c;
    }

    private static Instant secs(Instant i) {
        return i == null ? null : i.truncatedTo(ChronoUnit.SECONDS);
    }

    @Override
    public List<Schedule> list() {
        return rows.values().stream().map(MemScheduleStore::copy).collect(Collectors.toList());
    }

    @Override
    public Schedule find(long id) {
        return rows.containsKey(id) ? copy(rows.get(id)) : null;
    }

    @Override
    public Schedule findByUuid(String uuid) {
        return rows.values().stream().filter(s -> s.uuid.equals(uuid)).findFirst().map(MemScheduleStore::copy).orElse(null);
    }

    @Override
    public long insert(Schedule s) {
        s.id = ++seq;
        s.uuid = UUID.randomUUID().toString();
        s.created = Instant.parse("2026-12-02T01:00:00Z");
        s.nextFire = secs(s.nextFire);
        rows.put(s.id, copy(s));
        return s.id;
    }

    @Override
    public void saveEdit(Schedule s) {
        Schedule r = rows.get(s.id);
        r.cron = s.cron;
        r.windowEndMinutes = s.windowEndMinutes;
        r.state = s.state;
        r.nextFire = secs(s.nextFire);
    }

    @Override
    public void delete(long id) {
        rows.remove(id);
    }

    @Override
    public List<Schedule> due(Instant now) {
        return rows.values().stream().filter(s -> Schedule.ACTIVE.equals(s.state) && s.nextFire != null && !s.nextFire.isAfter(secs(now)))
                .map(MemScheduleStore::copy).collect(Collectors.toList());
    }

    @Override
    public List<Schedule> pending() {
        return rows.values().stream().filter(s -> s.pending).map(MemScheduleStore::copy).collect(Collectors.toList());
    }

    @Override
    public boolean claimFire(long id, Instant expectedNext, Instant newNext, Instant fired) {
        Schedule r = rows.get(id);
        if (r == null || !Schedule.ACTIVE.equals(r.state) || !Objects.equals(r.nextFire, secs(expectedNext))) {
            return false;
        }
        r.nextFire = secs(newNext);
        r.lastFire = secs(fired);
        return true;
    }

    @Override
    public void setRun(long id, long runId) {
        Schedule r = rows.get(id);
        r.lastRunId = runId;
        r.pending = true;
    }

    @Override
    public boolean settlePending(long id, long runId, int noCapacitySkips) {
        Schedule r = rows.get(id);
        if (r == null || !r.pending || r.lastRunId == null || r.lastRunId != runId) {
            return false;
        }
        r.pending = false;
        r.noCapacitySkips = noCapacitySkips;
        return true;
    }

    /** Test seam: overwrite the tick-owned columns too (an edit through {@link #saveEdit} never touches them). */
    public void insertCopyForTest(Schedule s) {
        rows.put(s.id, copy(s));
    }

    /** The rows a second server read before the first one ticked. */
    public static ScheduleStore stale(ScheduleStore real, List<Schedule> dueBefore) {
        return new ScheduleStore() {
            @Override
            public List<Schedule> list() {
                return real.list();
            }

            @Override
            public Schedule find(long id) {
                return real.find(id);
            }

            @Override
            public Schedule findByUuid(String uuid) {
                return real.findByUuid(uuid);
            }

            @Override
            public long insert(Schedule s) {
                return real.insert(s);
            }

            @Override
            public void saveEdit(Schedule s) {
                real.saveEdit(s);
            }

            @Override
            public void delete(long id) {
                real.delete(id);
            }

            @Override
            public List<Schedule> due(Instant now) {
                return new ArrayList<>(dueBefore);
            }

            @Override
            public List<Schedule> pending() {
                return real.pending();
            }

            @Override
            public boolean claimFire(long id, Instant e, Instant n, Instant f) {
                return real.claimFire(id, e, n, f);
            }

            @Override
            public void setRun(long id, long runId) {
                real.setRun(id, runId);
            }

            @Override
            public boolean settlePending(long id, long runId, int skips) {
                return real.settlePending(id, runId, skips);
            }
        };
    }
}
