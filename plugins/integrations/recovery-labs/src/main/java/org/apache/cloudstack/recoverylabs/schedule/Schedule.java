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

/** One row of {@code rl_schedule} (DESIGN 3.5). */
public class Schedule {
    public static final String ACTIVE = "Active";
    public static final String PAUSED = "Paused";

    public long id;
    public String uuid;
    public long jobId;
    /** Five fields, evaluated in {@code recoverylabs.timezone}. */
    public String cron;
    public int windowEndMinutes = 120;
    public String state = ACTIVE;
    /** Null while paused. */
    public Instant nextFire;
    public Instant lastFire;
    public Long lastRunId;
    /** The run queued by the last fire has not left the queue yet, so the window still applies to it. */
    public boolean pending;
    /** Scheduled runs in a row that waited out their window without capacity. */
    public int noCapacitySkips;
    public Long createdBy;
    public Instant created;
}
