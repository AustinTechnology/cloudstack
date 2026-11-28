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

/**
 * Server-owned, durable exclusion for an External VM that is being migrated between providers.
 *
 * <p>The hold lives in the database, never in VM details, a client-supplied job id or process memory. It has no
 * lease and no expiry: a lost reply, a crash, an archived job or a browser close leaves it in place. It is lifted
 * only by {@link #releaseAfterRollback} or {@link #releaseAfterRehome}, and both restore the HA flag recorded at
 * acquire as the last step of the same transaction (originally false stays false).
 *
 * <p>Every method throws on a store failure; none maps a failure to "not held".
 */
public interface MigrationHoldService {
    String PHASE_DRAINING = "draining";
    String PHASE_HELD = "held";
    String PHASE_REHOMED = "rehomed";

    /** True for a hold in any phase. A store failure throws. */
    boolean isHeld(long vmId);

    /** The subset of the given VM ids that are held, in one query. For bulk readers such as the power-state sync. */
    java.util.Set<Long> heldAmong(java.util.Collection<Long> vmIds);

    /** The hold, or null when none exists. */
    Hold get(long vmId);

    /**
     * Idempotent for the same VM id, VM UUID and job: a retry after a lost reply returns the existing hold.
     * First call: records the original HA flag, disables HA, reads it back and inserts the hold (phase
     * {@code draining}). Every call then tries to drain: when no API job, VM work job, orchestration step, HA work
     * item, provider operation lease or External instance lock is active the phase becomes {@code held}.
     * The caller must not cut over before the returned phase is {@code held}; it calls again until it is.
     *
     * @throws com.cloud.utils.exception.CloudRuntimeException when the VM is not an External VM, its UUID differs,
     *         it is already held by another job, or HA could not be read back as disabled
     */
    Hold acquire(long vmId, String vmUuid, String jobUuid);

    /**
     * Release after a rollback. The server checks that the VM record still has the binding it had at acquire and
     * that no rehome happened; the caller attests the facts it verified outside CloudStack.
     */
    void releaseAfterRollback(long vmId, String vmUuid, String jobUuid, boolean targetStopped, boolean sourceStateVerified);

    /** Release after a completed rehome (phase {@code rehomed}); anything else is refused. */
    void releaseAfterRehome(long vmId, String vmUuid, String jobUuid);

    /**
     * Plan-time guard for a provider VM identity that CloudStack does not own (the source VM, and the target VMID
     * the migration will create): refuses when a CloudStack instance already owns it, otherwise records a guard
     * that makes native adoption of that identity fail until
     * {@link #releaseSourceGuard}. Idempotent for the same job.
     */
    void guardUnmanagedSource(String jobUuid, String providerCluster, String providerVmid);

    /** Releases the guard of the job, normally after the native adoption of the migrated VM. */
    void releaseSourceGuard(String jobUuid, String providerCluster, String providerVmid);

    /** True when a migration guard exists for the provider identity. */
    boolean isSourceGuarded(String providerCluster, String providerVmid);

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

        public boolean isHeld() {
            return PHASE_HELD.equals(phase);
        }

        public boolean isRehomed() {
            return PHASE_REHOMED.equals(phase);
        }
    }
}
