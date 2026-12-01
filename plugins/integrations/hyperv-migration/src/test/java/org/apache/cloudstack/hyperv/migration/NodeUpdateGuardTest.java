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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.apache.cloudstack.hyperv.migration.NodeUpdateGuard.Job;
import org.junit.Test;

public class NodeUpdateGuardTest {
    private static final List<String> LIVE = List.of("planned", "creating_target", "target_created", "shutdown_requested", "source_off", "overlays_ready", "target_starting", "boot_check", "ready", "finalizing", "rollback_requested", "finalize_failed", "CORRUPT", "create_unconfirmed");

    private static Job job(String phase, String worker, String record, String op, boolean archived) { return new Job("job-1", phase, null, worker, record, op, false, archived); }
    private static String digest(Job... j) { return NodeUpdateGuard.blocker(List.of(j), true, false); }
    private static String access(Job... j) { return NodeUpdateGuard.blocker(List.of(j), false, true); }

    @Test public void noJobsAllowsEverything() {
        assertNull(NodeUpdateGuard.blocker(List.of(), true, true));
    }

    @Test public void unchangedValuesAreNeverBlocked() {
        assertNull(NodeUpdateGuard.blocker(List.of(job("planned", "running", null, "create", false)), false, false));
    }

    @Test public void everyLivePhaseBlocksDigestAndAccessChangesAndNamesTheJob() {
        for (String phase : LIVE) {
            for (String worker : new String[] {null, "finished", "stopped", "lost", "launch_failed"}) {
                Job j = job(phase, worker, null, null, false);
                assertTrue(phase, digest(j).contains("job-1")); assertTrue(phase, digest(j).contains("current engine"));
                assertTrue(phase, access(j).contains("job-1"));
            }
        }
    }

    @Test public void launchingOrRunningWorkerBlocksEvenWhenArchivedOrTerminalPhase() {
        for (String worker : new String[] {"launching", "running"}) {
            for (String phase : new String[] {"completed", "rolled_back", "cancelled"}) {
                assertNotNull(phase + worker, digest(job(phase, worker, "done", null, true)));
                assertNotNull(phase + worker, digest(job(phase, worker, "done", null, false)));
            }
        }
    }

    @Test public void pendingRecordOpBlocksEvenWhenArchived() {
        for (String op : new String[] {"create", "decide", "archive", "restore"}) {
            assertTrue(op, digest(job("completed", null, "done", op, true)).contains("job-1"));
            assertTrue(op, access(job("completed", null, "done", op, true)).contains(op));
        }
    }

    @Test public void completedNeedsRecordHandoverAndCleanupAcknowledgement() {
        assertTrue(digest(job("completed", "finished", null, null, false)).contains("record handover"));
        assertTrue(digest(job("completed", "finished", "done", null, false)).contains("cleanup is not acknowledged"));
        assertNull(digest(job("completed", "finished", "done", null, true)));
    }

    @Test public void rolledBackNeedsCleanupAcknowledgement() {
        assertTrue(digest(job("rolled_back", null, "done", null, false)).contains("cleanup is not acknowledged"));
        assertNull(digest(job("rolled_back", null, "done", null, true)));
        assertNull(digest(job("rolled_back", "finished", null, null, true)));
    }

    @Test public void cancelledIdleJobDoesNotBlockDigestButStillBlocksAccessUntilArchived() {
        assertNull(digest(job("cancelled", null, null, null, false)));
        assertNull(digest(job("cancelled", "finished", null, null, true)));
        assertTrue(access(job("cancelled", null, null, null, false)).contains("not archived"));
        assertNull(access(job("cancelled", null, null, null, true)));
    }

    @Test public void cancelledWithDecisionOrHoldBlocksDigest() {
        assertNotNull(digest(new Job("job-1", "cancelled", "prepare", null, null, null, false, false)));
        assertNotNull(digest(new Job("job-1", "cancelled", null, null, null, null, true, false)));
    }

    @Test public void archivedJobsAreTerminalForEveryPhase() {
        for (String phase : LIVE) { assertNull(phase, NodeUpdateGuard.blocker(List.of(job(phase, null, null, null, true)), true, true)); }
        assertNull(NodeUpdateGuard.blocker(List.of(job("completed", null, "done", null, true)), true, true));
    }

    @Test public void completedUnarchivedJobAllowsNothingButNamesIt() {
        String message = access(job("completed", null, "done", null, false));
        assertTrue(message, message.contains("job-1") && message.contains("archived"));
    }

    @Test public void digestAndAccessReasonsIdentifyTheFirstBlockingJobAmongMany() {
        Job done = new Job("old", "completed", null, null, "done", null, false, true);
        Job live = new Job("live", "source_off", null, "running", null, null, false, false);
        assertTrue(NodeUpdateGuard.blocker(List.of(done, live), true, false).contains("live"));
        assertTrue(NodeUpdateGuard.blocker(List.of(done, live), false, true).contains("live"));
        assertNull(NodeUpdateGuard.blocker(List.of(done), true, true));
        assertEquals(null, NodeUpdateGuard.blocker(List.of(done), true, false));
    }
}
