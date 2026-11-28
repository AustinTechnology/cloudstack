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
package com.cloud.vm;

/** Server-side durable exclusion for a VM being migrated between hypervisors.
 * Implementations must be backed by shared persistent storage, never VM details
 * or an in-process lock. A hold is intentionally not leased: process failure
 * leaves it in place for explicit operator recovery.
 */
public interface MigrationHoldService {
    /** True only for an active persistent hold. Store/DB failures must throw, not report false. */
    boolean isHeld(long vmId);

    /** Install a hold iff VM id/UUID match and no other hold or VM operation is in flight. */
    Hold acquire(long vmId, String vmUuid, String jobUuid, boolean originalHaEnabled);

    /** Current hold metadata; null only when no hold exists. */
    Hold get(long vmId);

    /** Restore the stored original HA value and release atomically, only for the exact owner job.
     * Caller must invoke this as the final mutation after verified target/rehome postconditions. */
    void release(long vmId, String vmUuid, String jobUuid);

    final class Hold {
        public final long vmId;
        public final String vmUuid;
        public final String jobUuid;
        public final boolean originalHaEnabled;
        public final String phase;

        public Hold(long vmId, String vmUuid, String jobUuid, boolean originalHaEnabled, String phase) {
            this.vmId = vmId;
            this.vmUuid = vmUuid;
            this.jobUuid = jobUuid;
            this.originalHaEnabled = originalHaEnabled;
            this.phase = phase;
        }
    }
}
