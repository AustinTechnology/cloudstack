package org.apache.cloudstack.hyperv.migration;

/** Typed safety seam for durable VM exclusion, HA preservation and atomic rehome/adoption. */
public interface MigrationRecordGuard {
    record Hold(String jobUuid, String vmUuid, boolean originalHaEnabled, long revision) { }
    Hold acquireAndDrain(String vmUuid, String jobUuid);
    Hold verifyHeld(String vmUuid, String jobUuid);
    void disableHaAndVerify(Hold hold);
    void restoreOriginalHaAndRelease(Hold hold, String verifiedOwnerState);
    void rehomeManagedVm(Hold hold, RehomeRequest request);
    void adoptUnmanagedVm(AdoptionRequest request);
    record RehomeRequest(String targetHostUuid, String targetClusterUuid, int targetVmid,
                         java.util.List<DiskRehome> disks, String engineJobId) { }
    record DiskRehome(String volumeUuid, String sourcePoolUuid, String targetPoolUuid,
                      String targetImage, HyperVMigrationService.StorageTier canonicalTier) { }
    record AdoptionRequest(String hostUuid, int vmid, String ownerAccountId, String offeringId,
                          String templateId, java.util.List<String> networkIds, String engineJobId) { }
}
