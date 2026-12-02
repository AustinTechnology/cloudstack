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
package org.apache.cloudstack.recoverylabs.engine;

import java.time.Clock;

import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Status;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Trigger;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RunControl;

/** Queues runs for the API and for the scheduler lane; admission decides when a queued run starts. */
public class RunControlImpl implements RunControl {
    private final RlStore store;
    private final HistoryService history;
    private final EngineSettings settings;
    private final Clock clock;

    public RunControlImpl(RlStore store, HistoryService history, EngineSettings settings, Clock clock) {
        this.store = store;
        this.history = history;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public RunRef enqueue(long jobId, Trigger trigger, Long userId, boolean dryRun, String restorePointPolicy) {
        EngineSettings cfg = settings.current();
        if ("off".equalsIgnoreCase(cfg.mode)) {
            throw new IllegalStateException("Recovery Labs is off (recoverylabs.mode)");
        }
        Job job = store.findJob(jobId);
        if (job == null) {
            throw new IllegalArgumentException("The verification job does not exist");
        }
        if (!"Enabled".equalsIgnoreCase(job.state)) {
            throw new IllegalStateException("The verification job is disabled");
        }
        if (hasActiveRun(jobId)) {
            throw new IllegalStateException("A run of this job is already queued or running");
        }
        Run r = new Run();
        r.jobId = job.id;
        r.domainId = job.domainId;
        r.haloClientId = job.haloClientId;
        r.trigger = trigger.db();
        r.startedBy = userId;
        r.dryRun = dryRun || "dryrun".equalsIgnoreCase(cfg.mode);
        r.policy = restorePointPolicy;
        r.queued = clock.instant();
        r.phase = Phase.QUEUED.name();
        r.status = Status.IN_PROGRESS.label();
        store.insertRun(r);
        history.record("job", job.uuid, "RUN_QUEUED", "Run queued (" + trigger.db() + (r.dryRun ? ", dry run" : "") + ")", userId);
        history.record("run", r.uuid, "QUEUED", "Run queued (" + trigger.db() + (r.dryRun ? ", dry run" : "") + ")", userId);
        return new RunRef(r.id, r.uuid, r.jobId, r.domainId, r.haloClientId, r.trigger, r.dryRun);
    }

    @Override
    public boolean hasActiveRun(long jobId) {
        for (Run r : store.activeRuns()) {
            if (r.jobId == jobId) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void recordSkipped(long jobId, String reason) {
        Job job = store.findJob(jobId);
        if (job != null) {
            history.record("job", job.uuid, "RUN_SKIPPED", reason, null);
        }
    }

    /**
     * Cancel. A queued run is closed on the spot as Cancelled (Status Completed); a run in flight is told to stop at its next step and always goes
     * through teardown.
     */
    @Override
    public void cancel(long runId, Long userId) {
        Run r = store.findRun(runId);
        if (r == null) {
            throw new IllegalArgumentException("The run does not exist");
        }
        if (Phase.DONE.name().equals(r.phase)) {
            throw new IllegalStateException("The run has already finished");
        }
        if (Phase.QUEUED.name().equals(r.phase)) {
            r.phase = Phase.DONE.name();
            r.result = Result.CANCELLED.label();
            r.status = Status.COMPLETED.label();
            r.ended = clock.instant();
            r.queueReason = null;
            r.message = "Cancelled before it started";
            store.saveRun(r);
        } else {
            store.requestCancel(runId);
        }
        history.record("run", r.uuid, "CANCEL", "Cancel requested", userId);
    }
}
