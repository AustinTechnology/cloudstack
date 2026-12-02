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
import java.util.ArrayList;
import java.util.List;

/** A second server's view of the store: it read the pending rows before the first server ticked. Everything else is the shared store. */
class ScheduleStoreView implements ScheduleStore {
    private final ScheduleStore real;
    private final List<Schedule> pendingBefore;

    ScheduleStoreView(ScheduleStore real, List<Schedule> pendingBefore) {
        this.real = real;
        this.pendingBefore = pendingBefore;
    }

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
        return real.due(now);
    }

    @Override
    public List<Schedule> pending() {
        return new ArrayList<>(pendingBefore);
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
}
