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

import java.util.List;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Status;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.VmState;

/**
 * The server-derived four-value Status and the run result (DESIGN 4.2, 3.6) as pure functions, so every rule has one place and a test.
 *
 * <p>Precedence (rev 2, note 1): a finished run whose teardown is incomplete is <b>Input Required</b> while its VLAN is quarantined, and becomes
 * <b>Failed</b> once an admin has released the leftovers. A result of <b>Cancelled</b> rolls up to Status <b>Completed</b> (rev 2, note 4): the
 * machinery did what the user asked. A result of Error is Failed; every other result is Completed, because "Not verified" means the product worked
 * and the backup failed verification.
 */
public final class StatusRules {
    private StatusRules() {
    }

    public static Status status(Phase phase, Result result, boolean teardownIncomplete, boolean released, boolean blockedWaiting) {
        if (phase != Phase.DONE) {
            return blockedWaiting ? Status.INPUT_REQUIRED : Status.IN_PROGRESS;
        }
        if (teardownIncomplete) {
            return released ? Status.FAILED : Status.INPUT_REQUIRED;
        }
        if (result == Result.ERROR) {
            return Status.FAILED;
        }
        return Status.COMPLETED;
    }

    /** One VM's contribution to the result. */
    public static final class VmOutcome {
        public final boolean required;
        public final VmState state;
        public final boolean warnings;

        public VmOutcome(boolean required, VmState state, boolean warnings) {
            this.required = required;
            this.state = state;
            this.warnings = warnings;
        }
    }

    /**
     * @param error a machinery error (not a failed check) ends the run as Error
     * @param cancelled the run was cancelled before it finished
     */
    public static Result result(List<VmOutcome> vms, boolean cancelled, boolean error) {
        if (error) {
            return Result.ERROR;
        }
        if (cancelled) {
            return Result.CANCELLED;
        }
        boolean anyHealthy = false;
        boolean warn = false;
        for (VmOutcome v : vms) {
            if (v.state == VmState.HEALTHY) {
                anyHealthy = true;
                warn |= v.warnings;
            } else if (v.required) {
                return Result.NOT_VERIFIED;
            } else {
                warn = true;
            }
        }
        if (!anyHealthy) {
            return Result.NOT_VERIFIED;
        }
        return warn ? Result.WARNINGS : Result.VERIFIED;
    }
}
