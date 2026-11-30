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

import java.util.Set;

/**
 * The operator-facing status of a migration job: exactly four values, derived from the mirrored job row. The phase column stays
 * as the detailed state; this is the answer to "does this need me, is it working, did it break, is it done".
 */
public enum JobStatus {
    IN_PROGRESS("In Progress"), FAILED("Failed"), COMPLETED("Completed"), INPUT_REQUIRED("Input Required");

    /** An intent without an answer for this long (a create whose reply was lost) is no longer "working". */
    static final long CREATE_UNCONFIRMED_AFTER_SECONDS = 120;
    /** A finished engine job whose record handover (or hold release), or an idle job with no worker, has not moved for this long needs attention. */
    static final long STALLED_AFTER_SECONDS = 600;

    private static final Set<String> TERMINAL = Set.of("completed", "rolled_back", "cancelled");

    private final String label;
    JobStatus(String label) { this.label = label; }
    public String label() { return label; }

    /**
     * @param phase engine phase (or the plugin's own {@code create_unconfirmed})
     * @param pendingDecision decision awaiting an operator, or null
     * @param workerStatus launching, running, finished, stopped, lost, launch_failed or null
     * @param recordState null until the CloudStack record handover (rehome, adoption, HA restore, hold release) finished
     * @param pendingRecordOp plugin intent in flight (create, decide, archive, restore) or null
     * @param idleSeconds seconds since the mirror last changed
     */
    public static JobStatus of(String phase, String pendingDecision, String workerStatus, String recordState, String pendingRecordOp, long idleSeconds) {
        if ("CORRUPT".equals(phase) || "finalize_failed".equals(phase)) { return FAILED; }
        if ("create_unconfirmed".equals(phase)) { return idleSeconds < CREATE_UNCONFIRMED_AFTER_SECONDS ? IN_PROGRESS : FAILED; }
        if ("decide".equals(pendingRecordOp)) { return IN_PROGRESS; } // an answer was sent; the engine readback decides what is next
        if (pendingDecision != null) { return INPUT_REQUIRED; }
        if ("launching".equals(workerStatus) || "running".equals(workerStatus)) { return IN_PROGRESS; }
        if ("lost".equals(workerStatus) || "launch_failed".equals(workerStatus)) { return FAILED; }
        if (TERMINAL.contains(phase)) {
            if ("cancelled".equals(phase) || recordState != null) { return COMPLETED; }
            return idleSeconds < STALLED_AFTER_SECONDS ? IN_PROGRESS : FAILED; // the poller retries the handover every tick; a long stall is a failure to look at
        }
        if ("rollback_requested".equals(phase) || "stopped".equals(workerStatus)) { return FAILED; }
        return idleSeconds < STALLED_AFTER_SECONDS ? IN_PROGRESS : FAILED;
    }
}
