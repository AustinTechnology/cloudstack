// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import static org.apache.cloudstack.hyperv.migration.JobStatus.COMPLETED;
import static org.apache.cloudstack.hyperv.migration.JobStatus.FAILED;
import static org.apache.cloudstack.hyperv.migration.JobStatus.INPUT_REQUIRED;
import static org.apache.cloudstack.hyperv.migration.JobStatus.IN_PROGRESS;
import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

/** The mapping table in the plugin README, one case per row. */
public class JobStatusTest {
    private static final List<String> ACTIVE = List.of("planned", "creating_target", "target_created", "shutdown_requested", "source_off", "overlays_ready", "target_starting", "boot_check", "ready", "finalizing");
    private static final long FRESH = 5, STALLED = JobStatus.STALLED_AFTER_SECONDS + 1;

    private static JobStatus s(String phase, String decision, String worker, String record, String op, long idle) { return JobStatus.of(phase, decision, worker, record, op, idle); }

    @Test public void fourLabelsOnly() {
        assertEquals(List.of("In Progress", "Failed", "Completed", "Input Required"), List.of(IN_PROGRESS.label(), FAILED.label(), COMPLETED.label(), INPUT_REQUIRED.label()));
    }

    @Test public void everyActivePhaseWithADecisionNeedsInput() {
        for (String phase : ACTIVE) { assertEquals(phase, INPUT_REQUIRED, s(phase, "prepare", null, null, null, FRESH)); assertEquals(phase, INPUT_REQUIRED, s(phase, "continue_cutover", "finished", null, null, STALLED)); }
    }

    @Test public void everyActivePhaseWithARunningWorkerIsInProgress() {
        for (String phase : ACTIVE) { assertEquals(phase, IN_PROGRESS, s(phase, null, "running", null, null, STALLED)); assertEquals(phase, IN_PROGRESS, s(phase, null, "launching", null, null, STALLED)); }
    }

    @Test public void everyActivePhaseWithALostWorkerFailsUnlessResumeIsOffered() {
        for (String phase : ACTIVE) {
            assertEquals(phase, FAILED, s(phase, null, "lost", null, null, FRESH));
            assertEquals(phase, FAILED, s(phase, null, "launch_failed", null, null, FRESH));
            assertEquals(phase, FAILED, s(phase, null, "stopped", null, null, FRESH));
            assertEquals(phase, INPUT_REQUIRED, s(phase, "resume_worker", "lost", null, null, FRESH));
        }
    }

    @Test public void everyActivePhaseBetweenStepsIsInProgressThenFailsWhenStalled() {
        for (String phase : ACTIVE) {
            assertEquals(phase, IN_PROGRESS, s(phase, null, null, null, null, FRESH));
            assertEquals(phase, IN_PROGRESS, s(phase, null, "finished", null, null, FRESH));
            assertEquals(phase, FAILED, s(phase, null, "finished", null, null, STALLED));
        }
    }

    @Test public void finalizeFailedIsFailedEvenWhenARetryIsOffered() {
        assertEquals(FAILED, s("finalize_failed", null, null, null, null, FRESH));
        assertEquals(FAILED, s("finalize_failed", "finalize_retry", "finished", null, null, FRESH));
        assertEquals(FAILED, s("finalize_failed", null, "running", null, null, FRESH));
    }

    @Test public void corruptIsFailed() {
        assertEquals(FAILED, s("CORRUPT", null, null, null, null, FRESH));
        assertEquals(FAILED, s("CORRUPT", "cleanup_ack", null, null, null, FRESH));
    }

    @Test public void rollbackRequested() {
        assertEquals(INPUT_REQUIRED, s("rollback_requested", "rollback", null, null, null, FRESH));
        assertEquals(INPUT_REQUIRED, s("rollback_requested", "rollback_cancel", "finished", null, null, FRESH));
        assertEquals(IN_PROGRESS, s("rollback_requested", null, "running", null, null, FRESH));
        assertEquals(FAILED, s("rollback_requested", null, null, null, null, FRESH));
        assertEquals(FAILED, s("rollback_requested", null, "finished", null, null, FRESH));
    }

    @Test public void completedNeedsRecordHandoverAndCleanupAcknowledged() {
        assertEquals(IN_PROGRESS, s("completed", null, "finished", null, null, FRESH));          // rehome / adoption / HA restore not done
        assertEquals(FAILED, s("completed", null, "finished", null, null, STALLED));             // handover stuck
        assertEquals(INPUT_REQUIRED, s("completed", "cleanup_ack", "finished", "rehomed", null, FRESH));
        assertEquals(INPUT_REQUIRED, s("completed", "cleanup_ack", "finished", null, null, FRESH));
        assertEquals(COMPLETED, s("completed", null, "finished", "rehomed", null, STALLED));
        assertEquals(COMPLETED, s("completed", null, null, "adopted", null, FRESH));
    }

    @Test public void rolledBackNeedsHoldReleaseAndAcknowledgement() {
        assertEquals(IN_PROGRESS, s("rolled_back", null, "finished", null, null, FRESH));
        assertEquals(FAILED, s("rolled_back", null, "finished", null, null, STALLED));
        assertEquals(INPUT_REQUIRED, s("rolled_back", "ack_finished", "finished", "released", null, FRESH));
        assertEquals(COMPLETED, s("rolled_back", null, "finished", "released", null, STALLED));
    }

    @Test public void cancelledIsCompletedUnlessADecisionIsPending() {
        assertEquals(COMPLETED, s("cancelled", null, null, null, null, STALLED));
        assertEquals(INPUT_REQUIRED, s("cancelled", "ack_finished", null, null, null, FRESH));
    }

    @Test public void createUnconfirmedIsFailedOnceItIsOverdue() {
        assertEquals(IN_PROGRESS, s("create_unconfirmed", null, null, null, "create", FRESH));
        assertEquals(FAILED, s("create_unconfirmed", null, null, null, "create", JobStatus.CREATE_UNCONFIRMED_AFTER_SECONDS));
    }

    @Test public void anAnswerInFlightIsInProgressUntilTheReadback() {
        for (String phase : ACTIVE) { assertEquals(phase, IN_PROGRESS, s(phase, "prepare", null, null, "decide", FRESH)); }
        assertEquals(IN_PROGRESS, s("completed", "cleanup_ack", "finished", "rehomed", "decide", FRESH));
    }

    @Test public void archiveAndRestoreIntentsDoNotChangeTheStatus() {
        assertEquals(COMPLETED, s("completed", null, "finished", "rehomed", "archive", FRESH));
        assertEquals(COMPLETED, s("rolled_back", null, "finished", "released", "restore", FRESH));
    }
}
