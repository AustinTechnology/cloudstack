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
package org.apache.cloudstack.recoverylabs.spi;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;

/** Core: how a lane (the scheduler, later failover test) starts a run. The engine's admission decides when it actually starts. */
public interface RunControl {
    /**
     * Queues a run of the job. Refuses when the job is disabled, when the mode is {@code off}, or (for {@code schedule}) when a run of the job is
     * already queued or running; the caller then records the skip with {@link #recordSkipped}.
     */
    RunRef enqueue(long jobId, Trigger trigger, Long userId, boolean dryRun, String restorePointPolicy);

    /** True when the job has a run that is queued or still running. */
    boolean hasActiveRun(long jobId);

    /**
     * Cancels a run. A queued run is closed at once (result Cancelled, Status Completed); a run in flight stops at its next step and is always torn down.
     * The scheduler uses it for a fire that waited longer than its window.
     */
    void cancel(long runId, Long userId);

    /** History entry on the job: a scheduled fire that did not start (previous run still active, no capacity). */
    void recordSkipped(long jobId, String reason);
}
