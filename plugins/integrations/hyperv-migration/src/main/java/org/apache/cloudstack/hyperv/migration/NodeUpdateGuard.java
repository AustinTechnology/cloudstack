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

import java.util.List;

/**
 * Decides whether a node access row may be updated while migration jobs reference it, from the job mirror alone.
 *
 * <p>A job is <b>terminal</b> (engine has nothing left to do for it, CloudStack has nothing pending) when it is archived (cleanup
 * acknowledged, which hides completed and rolled-back jobs), or it is cancelled and idle. Anything else is <b>non-terminal</b>:
 * in particular a completed or rolled-back job that is not yet archived still needs the engine for {@code cleanup_ack}.
 *
 * <ul>
 * <li>Changing the engine digest needs every referencing job to be terminal. The digest pins the engine artifact the plugin will
 * talk to; a non-terminal job (running worker, decision pending, failed and awaiting resume/rollback, or completed awaiting cleanup)
 * is resumed or finalised by whatever engine the node row names, and its on-disk journal was written by the old one, so swapping the
 * engine mid-job could strand or corrupt it.</li>
 * <li>Changing cluster, host pins, public key, SSH user or management addresses is refused while any job that is not archived
 * references the node: those define who the plugin talks to and how, and a cancelled-but-unarchived job is still shown to the operator.</li>
 * </ul>
 */
final class NodeUpdateGuard {
    private NodeUpdateGuard() { }

    /** One referencing row of hvmig_job. */
    static final class Job {
        final String uuid, phase, pendingDecision, workerStatus, recordState, pendingRecordOp; final boolean requiresHold, archived;
        Job(String uuid, String phase, String pendingDecision, String workerStatus, String recordState, String pendingRecordOp, boolean requiresHold, boolean archived) {
            this.uuid = uuid; this.phase = phase; this.pendingDecision = pendingDecision; this.workerStatus = workerStatus; this.recordState = recordState;
            this.pendingRecordOp = pendingRecordOp; this.requiresHold = requiresHold; this.archived = archived;
        }
        String uuid() { return uuid; } String phase() { return phase; } String pendingDecision() { return pendingDecision; } String workerStatus() { return workerStatus; }
        String recordState() { return recordState; } String pendingRecordOp() { return pendingRecordOp; } boolean requiresHold() { return requiresHold; } boolean archived() { return archived; }
    }

    static boolean workerBusy(Job j) { return "launching".equals(j.workerStatus()) || "running".equals(j.workerStatus()); }

    /** True when the engine or the plugin may still act on this job. */
    static boolean nonTerminal(Job j) {
        if (j.pendingRecordOp() != null || workerBusy(j)) { return true; } // an intent in flight, even on an archived row (restore), or a live worker
        if (j.archived()) { return false; }
        if ("cancelled".equals(j.phase())) { return j.pendingDecision() != null || j.requiresHold(); }
        return true; // includes completed/rolled_back awaiting cleanup acknowledgement, and completed with no record handover yet
    }

    static String why(Job j) {
        if (j.pendingRecordOp() != null) { return "a " + j.pendingRecordOp() + " is pending"; }
        if (workerBusy(j)) { return "its worker is " + j.workerStatus(); }
        if (j.requiresHold() || j.pendingDecision() != null) { return "it is waiting for a decision" + (j.pendingDecision() == null ? "" : " (" + j.pendingDecision() + ")"); }
        if ("completed".equals(j.phase()) && j.recordState() == null) { return "it is completed but the CloudStack record handover has not finished"; }
        if ("completed".equals(j.phase()) || "rolled_back".equals(j.phase())) { return "it is " + j.phase() + " but cleanup is not acknowledged"; }
        return "it is in phase " + j.phase();
    }

    /** @return null when the update may proceed, otherwise the operator-facing reason naming the blocking job. */
    static String blocker(List<Job> jobs, boolean digestChanged, boolean accessChanged) {
        if (accessChanged) {
            for (Job j : jobs) {
                if (!j.archived() || j.pendingRecordOp() != null) {
                    return "Node access is in use by job " + j.uuid() + " (" + (j.archived() ? why(j) : "not archived; " + why(j)) + "); cluster, host pins, public key, SSH user and addresses can only change when every job using it is archived";
                }
            }
        }
        if (digestChanged) {
            for (Job j : jobs) {
                if (nonTerminal(j)) {
                    return "Engine digest cannot change while job " + j.uuid() + " may still need the current engine to resume or finish (" + why(j) + "); archive, cancel or finish it first";
                }
            }
        }
        return null;
    }
}
