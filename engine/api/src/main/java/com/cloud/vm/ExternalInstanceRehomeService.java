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

import java.util.List;

/**
 * Moves an existing, CloudStack-managed External VM from its current provider cluster (Hyper-V) to a provider
 * host (Proxmox) in place: the VM row keeps its UUID, owner, NIC ids, MACs and IPs; nothing is created or deleted.
 *
 * <p>{@link #rehome} is one database transaction. It runs only while the VM is held by the same job (phase
 * {@code held}) and the caller attests that the disks are finalized and standalone at the target. It is verified
 * before commit with the adoption verifier (record against a fresh provider read); any failure rolls everything
 * back and leaves the hold untouched. The hold is not released here: call
 * {@link MigrationHoldService#releaseAfterRehome} afterwards.
 */
public interface ExternalInstanceRehomeService {
    /**
     * Static checks that can be made before cutover (the target VM does not exist yet, so
     * {@code targetVmid} and {@code VolumeMove#providerDisk} may be unset). Returns the blockers; an empty list
     * means the VM can be rehomed. A migration must not start cutover while this is not empty.
     */
    List<String> preflight(RehomeRequest request);

    /**
     * Idempotent: after a lost reply, calling again with the same request returns the result with
     * {@code alreadyRehomed} true once the transaction has committed.
     *
     * @throws com.cloud.exception.InvalidParameterValueException when the case is unsupported or verification fails
     */
    RehomeResult rehome(RehomeRequest request);

    /** Canonical provider cluster name of an External host (the identity used by adoption claims and source guards). */
    String providerCluster(long hostId);

    /**
     * Adopt a provider instance that CloudStack does not own, through the existing native adoption (same rules as
     * {@code adoptExternalInstance}). The caller's CallContext must be a root administrator. A dry run writes nothing
     * and returns null; otherwise the UUID of the adopted VM.
     */
    String adoptUnmanaged(long hostId, int vmid, long serviceOfferingId, long templateId, String accountName, long domainId,
            String name, boolean dryRun);

    final class VolumeMove {
        public final String volumeUuid;
        /** The disk of the target VM that is this volume, as the provider reports it (for example scsi0). */
        public final String providerDisk;
        /** Required only when more than one disk offering of the volume's tier is eligible on the target pool. */
        public final Long targetDiskOfferingId;

        public VolumeMove(String volumeUuid, String providerDisk, Long targetDiskOfferingId) {
            this.volumeUuid = volumeUuid;
            this.providerDisk = providerDisk;
            this.targetDiskOfferingId = targetDiskOfferingId;
        }
    }

    final class RehomeRequest {
        public final long vmId;
        public final String vmUuid;
        public final String jobUuid;
        /** The CloudStack host that maps the provider node the VM now runs on. */
        public final long targetHostId;
        /** The VMID of the target VM at the provider; 0 for {@link #preflight}. */
        public final int targetVmid;
        /** Attestation by the migration engine that the final disks are verified standalone (no overlay) at the target. */
        public final boolean disksFinalizedStandalone;
        public final List<VolumeMove> volumes;

        public RehomeRequest(long vmId, String vmUuid, String jobUuid, long targetHostId, int targetVmid,
                boolean disksFinalizedStandalone, List<VolumeMove> volumes) {
            this.vmId = vmId;
            this.vmUuid = vmUuid;
            this.jobUuid = jobUuid;
            this.targetHostId = targetHostId;
            this.targetVmid = targetVmid;
            this.disksFinalizedStandalone = disksFinalizedStandalone;
            this.volumes = volumes == null ? List.of() : List.copyOf(volumes);
        }
    }

    final class RehomeResult {
        public final String vmUuid;
        public final String targetCluster;
        public final String targetNode;
        public final int targetVmid;
        public final String claimId;
        public final int claimGeneration;
        public final boolean alreadyRehomed;
        /** One line per repointed volume: uuid, pool, path, tier, disk offering. */
        public final List<String> volumes;

        public RehomeResult(String vmUuid, String targetCluster, String targetNode, int targetVmid, String claimId,
                int claimGeneration, boolean alreadyRehomed, List<String> volumes) {
            this.vmUuid = vmUuid;
            this.targetCluster = targetCluster;
            this.targetNode = targetNode;
            this.targetVmid = targetVmid;
            this.claimId = claimId;
            this.claimGeneration = claimGeneration;
            this.alreadyRehomed = alreadyRehomed;
            this.volumes = List.copyOf(volumes);
        }
    }
}
