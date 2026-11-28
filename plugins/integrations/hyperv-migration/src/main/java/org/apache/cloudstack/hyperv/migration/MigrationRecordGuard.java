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

/** Typed safety seam for durable VM exclusion, HA preservation and atomic rehome/adoption. */
public interface MigrationRecordGuard {
    final class Hold {
        private final String jobUuid;
        private final String vmUuid;
        private final boolean originalHaEnabled;
        private final long revision;

        public Hold(String jobUuid, String vmUuid, boolean originalHaEnabled, long revision) {
            this.jobUuid = jobUuid;
            this.vmUuid = vmUuid;
            this.originalHaEnabled = originalHaEnabled;
            this.revision = revision;
        }

        public String jobUuid() { return jobUuid; }

        public String vmUuid() { return vmUuid; }

        public boolean originalHaEnabled() { return originalHaEnabled; }

        public long revision() { return revision; }
    }
    /** Integration must supply an orchestrator that acquires and verifies the hold. Presence alone is not authority. */
    static void rejectUnwiredAffirmative(String answer) {
        if ("yes".equals(answer)) { throw new IllegalStateException("Migration hold and rehome service unavailable. No action taken."); }
    }
    Hold acquireAndDrain(String vmUuid, String jobUuid);
    Hold verifyHeld(String vmUuid, String jobUuid);
    void disableHaAndVerify(Hold hold);
    void restoreOriginalHaAndRelease(Hold hold, String verifiedOwnerState);
    void rehomeManagedVm(Hold hold, RehomeRequest request);
    void adoptUnmanagedVm(AdoptionRequest request);
    final class RehomeRequest {
        private final String targetHostUuid;
        private final String targetClusterUuid;
        private final int targetVmid;
        private final java.util.List<DiskRehome> disks;
        private final String engineJobId;

        public RehomeRequest(String targetHostUuid, String targetClusterUuid, int targetVmid, java.util.List<DiskRehome> disks, String engineJobId) {
            this.targetHostUuid = targetHostUuid;
            this.targetClusterUuid = targetClusterUuid;
            this.targetVmid = targetVmid;
            this.disks = disks;
            this.engineJobId = engineJobId;
        }

        public String targetHostUuid() { return targetHostUuid; }

        public String targetClusterUuid() { return targetClusterUuid; }

        public int targetVmid() { return targetVmid; }

        public java.util.List<DiskRehome> disks() { return disks; }

        public String engineJobId() { return engineJobId; }
    }
    final class DiskRehome {
        private final String volumeUuid;
        private final String sourcePoolUuid;
        private final String targetPoolUuid;
        private final String targetImage;
        private final HyperVMigrationService.StorageTier canonicalTier;

        public DiskRehome(String volumeUuid, String sourcePoolUuid, String targetPoolUuid, String targetImage, HyperVMigrationService.StorageTier canonicalTier) {
            this.volumeUuid = volumeUuid;
            this.sourcePoolUuid = sourcePoolUuid;
            this.targetPoolUuid = targetPoolUuid;
            this.targetImage = targetImage;
            this.canonicalTier = canonicalTier;
        }

        public String volumeUuid() { return volumeUuid; }

        public String sourcePoolUuid() { return sourcePoolUuid; }

        public String targetPoolUuid() { return targetPoolUuid; }

        public String targetImage() { return targetImage; }

        public HyperVMigrationService.StorageTier canonicalTier() { return canonicalTier; }
    }
    final class AdoptionRequest {
        private final String hostUuid;
        private final int vmid;
        private final String ownerAccountId;
        private final String offeringId;
        private final String templateId;
        private final java.util.List<String> networkIds;
        private final String engineJobId;

        public AdoptionRequest(String hostUuid, int vmid, String ownerAccountId, String offeringId, String templateId, java.util.List<String> networkIds, String engineJobId) {
            this.hostUuid = hostUuid;
            this.vmid = vmid;
            this.ownerAccountId = ownerAccountId;
            this.offeringId = offeringId;
            this.templateId = templateId;
            this.networkIds = networkIds;
            this.engineJobId = engineJobId;
        }

        public String hostUuid() { return hostUuid; }

        public int vmid() { return vmid; }

        public String ownerAccountId() { return ownerAccountId; }

        public String offeringId() { return offeringId; }

        public String templateId() { return templateId; }

        public java.util.List<String> networkIds() { return networkIds; }

        public String engineJobId() { return engineJobId; }
    }
}
