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
import java.util.List;

/**
 * Persistence of {@code rl_schedule}. Every change the tick makes is a compare-and-set, so two management servers ticking at once fire a schedule
 * once. Instants are whole seconds.
 */
public interface ScheduleStore {
    List<Schedule> list();

    Schedule find(long id);

    Schedule findByUuid(String uuid);

    long insert(Schedule s);

    /** An admin's edit: cron, window, state and next fire only. The columns the tick owns are not written, so an edit never loses a pending run. */
    void saveEdit(Schedule s);

    void delete(long id);

    /** Active schedules whose next fire is at or before {@code now}. */
    List<Schedule> due(Instant now);

    /** Schedules whose last queued run has not left the queue. */
    List<Schedule> pending();

    /** Moves the next fire on and stamps the last fire, only if the next fire is still {@code expectedNext}. False when another server got there first. */
    boolean claimFire(long id, Instant expectedNext, Instant newNext, Instant fired);

    void setRun(long id, long runId);

    /** Ends the wait of the run, only if the schedule is still waiting for it. */
    boolean settlePending(long id, long runId, int noCapacitySkips);
}
