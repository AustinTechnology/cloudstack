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
package org.apache.cloudstack.hypervisor.external.adoption;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.inject.Inject;

import org.apache.cloudstack.affinity.AffinityGroupVO;
import org.apache.cloudstack.affinity.AffinityGroupVMMapVO;
import org.apache.cloudstack.affinity.dao.AffinityGroupDao;
import org.apache.cloudstack.affinity.dao.AffinityGroupVMMapDao;
import org.apache.cloudstack.extension.Extension;
import org.apache.cloudstack.extension.ExtensionHelper;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.hypervisor.external.refresh.ExternalVmConfiguration;
import org.apache.cloudstack.hypervisor.external.storage.ExternalPrimaryDataStoreProvider;
import org.apache.cloudstack.hypervisor.external.storage.ExternalStorageInventory;
import org.apache.cloudstack.hypervisor.external.storage.ExternalVolumeSync;
import org.apache.cloudstack.storage.datastore.db.PrimaryDataStoreDao;
import org.apache.cloudstack.storage.datastore.db.StoragePoolVO;

import com.cloud.agent.AgentManager;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.host.HostVO;
import com.cloud.host.dao.HostDao;
import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.network.dao.NetworkDao;
import com.cloud.network.dao.NetworkVO;
import com.cloud.storage.DiskOfferingVO;
import com.cloud.storage.StoragePoolStatus;
import com.cloud.storage.Volume;
import com.cloud.storage.VolumeVO;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.storage.dao.SnapshotDao;
import com.cloud.storage.dao.VolumeDao;
import com.cloud.user.Account;
import com.cloud.user.AccountService;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.db.Transaction;
import com.cloud.utils.db.TransactionCallback;
import com.cloud.utils.db.TransactionLegacy;
import com.cloud.vm.ExternalInstanceRehomeService;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.NicVO;
import com.cloud.vm.UserVmVO;
import com.cloud.vm.VMInstanceDetailVO;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.UserVmDao;
import com.cloud.vm.dao.VMInstanceDao;
import com.cloud.vm.dao.VMInstanceDetailsDao;
import com.cloud.vm.snapshot.dao.VMSnapshotDao;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Moves an existing External VM from one provider cluster to another in one database transaction. See
 * {@link ExternalInstanceRehomeService}. Nothing is written at a provider: the target VM already exists and is
 * only read, before the transaction and again, through the adoption verifier, just before it commits.
 */
public class ExternalInstanceRehome extends ManagerBase implements ExternalInstanceRehomeService, Configurable {
    public static final ConfigKey<String> TIER_CATALOG = new ConfigKey<>("Advanced", String.class,
            "external.migration.storage.tier.catalog", "",
            "JSON object mapping a raw storage tag to one canonical tier: Standard SSD, Premium HDD or Standard HDD. "
            + "A migrated disk must land on storage of the same tier as its source.", true);
    static final List<String> TIERS = List.of("Standard SSD", "Premium HDD", "Standard HDD");
    private static final String[] IDENTITY = {"proxmox_vmid", "proxmox_cluster", "adopt_existing", "adopt_claim_id",
            "adopt_claim_generation", "adopt_manifest_sha256", "adopt_manifest_json"};
    private static final String[] PREFIXES = {"", "External:", "external."};

    @Inject VMInstanceDao vmDao;
    @Inject UserVmDao userVmDao;
    @Inject VMInstanceDetailsDao detailsDao;
    @Inject HostDao hostDao;
    @Inject VolumeDao volumeDao;
    @Inject PrimaryDataStoreDao poolDao;
    @Inject DiskOfferingDao diskOfferingDao;
    @Inject NicDao nicDao;
    @Inject NetworkDao networkDao;
    @Inject SnapshotDao snapshotDao;
    @Inject VMSnapshotDao vmSnapshotDao;
    @Inject AffinityGroupVMMapDao affinityGroupVMMapDao;
    @Inject AffinityGroupDao affinityGroupDao;
    @Inject AccountService accountService;
    @Inject DomainDao domainDao;
    @Inject DataCenterDao dataCenterDao;
    @Inject ExtensionHelper extensionHelper;
    @Inject ExtensionsManager extensionsManager;
    @Inject NativeInstanceAdoption adoption;
    @Inject NativeManagedAdoptionVerifier verifier;
    @Inject ExternalVolumeSync volumeSync;
    @Inject ExternalStorageInventory inventory;
    @Inject ExternalMigrationHoldService holds;
    @Inject MigrationHoldService holdService;

    @Override public String getConfigComponentName() { return ExternalInstanceRehome.class.getSimpleName(); }
    @Override public ConfigKey<?>[] getConfigKeys() { return new ConfigKey<?>[] {TIER_CATALOG}; }

    AdoptionRegistry registry() { return new AdoptionRegistry(); }

    String catalogJson() { return TIER_CATALOG.value(); }

    private static InvalidParameterValueException refuse(String why) { return new InvalidParameterValueException("Rehome refused: " + why); }

    // ---- storage tiers -------------------------------------------------------------------------------------

    /** raw tag to canonical tier. Never by name or substring. */
    Map<String, String> catalog() {
        String json = catalogJson();
        if (json == null || json.trim().isEmpty()) {
            throw refuse("the storage tier catalog (external.migration.storage.tier.catalog) is not set");
        }
        try {
            Map<String, String> map = new LinkedHashMap<>();
            new ObjectMapper().readTree(json).fields().forEachRemaining(e -> {
                if (!e.getValue().isTextual() || !TIERS.contains(e.getValue().textValue())) {
                    throw new IllegalArgumentException(e.getKey());
                }
                map.put(e.getKey(), e.getValue().textValue());
            });
            return map;
        } catch (Exception e) {
            throw refuse("the storage tier catalog is not a JSON object of tag to Standard SSD, Premium HDD or Standard HDD");
        }
    }

    /** The one canonical tier of a tag set. Missing or conflicting tiers throw. Tags outside the catalog are not tiers. */
    static String tierOf(Collection<String> tags, Map<String, String> catalog, String what) {
        Set<String> found = new LinkedHashSet<>();
        if (tags != null) {
            for (String tag : tags) {
                String tier = catalog.get(tag);
                if (tier != null) {
                    found.add(tier);
                }
            }
        }
        if (found.isEmpty()) {
            throw refuse(what + " has no tier tag in the catalog");
        }
        if (found.size() > 1) {
            throw refuse(what + " has conflicting tier tags " + found);
        }
        return found.iterator().next();
    }

    private static List<String> tags(DiskOfferingVO offering) {
        String[] array = offering == null ? null : offering.getTagsArray();
        return array == null ? List.of() : List.of(array);
    }

    // ---- details helpers -----------------------------------------------------------------------------------

    private String detail(long id, String name) {
        List<VMInstanceDetailVO> rows = detailsDao.findDetails(id, name);
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        if (rows.size() != 1 || rows.get(0).getValue() == null || rows.get(0).getValue().isEmpty()) {
            throw refuse("instance detail " + name + " is duplicated or empty");
        }
        return rows.get(0).getValue();
    }

    private String alias(long id, String key) {
        String result = null;
        for (String prefix : PREFIXES) {
            String value = detail(id, prefix + key);
            if (value != null) {
                if (result != null && !result.equals(value)) {
                    throw refuse("instance detail aliases of " + key + " disagree");
                }
                result = value;
            }
        }
        return result;
    }

    private Map<String, String> hostDetails(HostVO host) {
        Map<String, Map<String, String>> access = extensionsManager.getExternalAccessDetails(host, null);
        Map<String, String> details = access == null ? null : access.get("host");
        return details == null ? Map.of() : details;
    }

    // ---- the plan ------------------------------------------------------------------------------------------

    private static final class VolumePlan {
        VolumeVO volume;
        StoragePoolVO pool;
        DiskOfferingVO offering;
        String disk, path, tier;
        String oldPool, oldPath, oldOffering;
    }

    private static final class Plan {
        VMInstanceVO vm;
        HostVO target;
        String targetCluster, targetNode, oldCluster, recordedCluster, oldVmid, oldClaimId, oldGeneration;
        ExternalVmConfiguration snapshot;
        List<VolumePlan> volumes = new ArrayList<>();
        Account owner;
        String domainUuid;
        Map<ExternalVmConfiguration.Nic, NetworkVO> nics = new LinkedHashMap<>();
    }

    @Override
    public List<String> preflight(RehomeRequest request) {
        List<String> blockers = new ArrayList<>();
        try {
            plan(request, false);
        } catch (InvalidParameterValueException e) {
            blockers.add(e.getMessage());
        }
        return blockers;
    }

    private Plan plan(RehomeRequest request, boolean forRehome) {
        Plan plan = new Plan();
        VMInstanceVO vm = vmDao.findById(request.vmId);
        if (vm == null || vm.getRemoved() != null || !vm.getUuid().equals(request.vmUuid)) {
            throw refuse("the VM does not exist with this UUID");
        }
        if (vm.getType() != VirtualMachine.Type.User || vm.getHypervisorType() != HypervisorType.External
                || (vm.getState() != VirtualMachine.State.Running && vm.getState() != VirtualMachine.State.Stopped)) {
            throw refuse("only a running or stopped External user VM can be rehomed");
        }
        plan.vm = vm;
        plan.oldVmid = alias(vm.getId(), "proxmox_vmid");
        plan.recordedCluster = alias(vm.getId(), "proxmox_cluster");
        plan.oldClaimId = alias(vm.getId(), "adopt_claim_id");
        plan.oldGeneration = alias(vm.getId(), "adopt_claim_generation");
        if (plan.oldClaimId != null && (plan.oldGeneration == null || registry().idleStamp(vm.getUuid()) == null)) {
            throw refuse("the VM's adoption claim is not managed and idle");
        }

        Long sourceHostId = vm.getHostId() != null ? vm.getHostId() : vm.getLastHostId();
        HostVO source = sourceHostId == null ? null : hostDao.findById(sourceHostId);
        // A guest the extension deployed itself records only proxmox_vmid; adoption also records proxmox_cluster.
        // Without an adoption claim, its provider cluster is that of the External host it runs on.
        plan.oldCluster = plan.recordedCluster != null || plan.oldClaimId != null || source == null
                ? plan.recordedCluster : hostDetails(source).get("proxmox_cluster");
        if (plan.oldVmid == null || plan.oldCluster == null) {
            throw refuse("the VM has no provider identity details");
        }
        if (source == null || source.getHypervisorType() != HypervisorType.External || source.getClusterId() == null
                || !plan.oldCluster.equals(hostDetails(source).get("proxmox_cluster"))) {
            throw refuse("the VM's current host is not in its recorded provider cluster");
        }
        HostVO target = hostDao.findById(request.targetHostId);
        if (target == null || target.getRemoved() != null || target.getHypervisorType() != HypervisorType.External || target.getClusterId() == null
                || target.getDataCenterId() != vm.getDataCenterId()) {
            throw refuse("the target host is not an External host of the VM's zone");
        }
        Extension extension = extensionHelper.getExtensionForCluster(target.getClusterId());
        if (extension == null || !extensionHelper.isInstanceGetConfigSupported(extension.getId())) {
            throw refuse("the target cluster's extension does not support configuration snapshots");
        }
        Map<String, String> targetDetails = hostDetails(target);
        try {
            plan.targetCluster = AdoptionRegistry.canonicalCluster(targetDetails.get("proxmox_cluster"));
        } catch (RuntimeException e) {
            throw refuse("the target host has no exact provider cluster identity");
        }
        plan.targetNode = targetDetails.get("node");
        if (plan.targetNode == null || plan.targetNode.isEmpty()) {
            throw refuse("the target host has no provider node");
        }
        if (plan.targetCluster.equals(plan.oldCluster)) {
            throw refuse("the target is the VM's current provider cluster");
        }
        if (!"true".equals(targetDetails.get("native_adoption_lifecycle")) || !"true".equals(targetDetails.get("native_adoption_status"))) {
            throw refuse("native adoption status and lifecycle are not enabled on the target host");
        }
        plan.target = target;

        // Constraints that cannot move with the VM.
        if (!vmSnapshotDao.findByVm(vm.getId()).isEmpty()) {
            throw refuse("the VM has VM snapshots at the source provider");
        }
        UserVmVO userVm = userVmDao.findById(vm.getId());
        if (userVm != null && userVm.getIsoId() != null) {
            throw refuse("an ISO is attached");
        }
        if (vm.getBackupOfferingId() != null) {
            throw refuse("the VM is assigned to a backup offering; remove it from backup first");
        }
        for (AffinityGroupVMMapVO map : affinityGroupVMMapDao.listByInstanceId(vm.getId())) {
            AffinityGroupVO group = affinityGroupDao.findById(map.getAffinityGroupId());
            if (group != null && "ExplicitDedication".equals(group.getType())) {
                throw refuse("the VM is in an explicit dedication group of the source");
            }
        }
        plan.owner = accountService.getAccount(vm.getAccountId());
        if (plan.owner == null || plan.owner.getType() == Account.Type.PROJECT) {
            throw refuse("the VM's owner is unavailable or a project");
        }
        plan.domainUuid = domainDao.findById(plan.owner.getDomainId()).getUuid();

        planVolumes(plan, request, forRehome);

        if (forRehome) {
            if (request.targetVmid <= 0) {
                throw refuse("a positive target VMID is required");
            }
            plan.snapshot = adoption.snapshot(target, plan.targetCluster, request.targetVmid);
            ExternalVmConfiguration snapshot = plan.snapshot;
            if (!plan.targetNode.equals(snapshot.node)) {
                throw refuse("the target VM runs on node " + snapshot.node + ", not on the node of the target host");
            }
            String power = vm.getState() == VirtualMachine.State.Running ? "running" : "stopped";
            if (!power.equals(snapshot.power)) {
                throw refuse("the target VM is " + snapshot.power + " but the CloudStack VM is " + power);
            }
            // In place: the migration engine names the target after the VM's own instance name (i-2-494-VM).
            adoption.requireUnmapped(plan.targetCluster, request.targetVmid, snapshot.name, vm.getId());
            Map<String, NicVO> byMac = new LinkedHashMap<>();
            for (NicVO nic : nicDao.listByVmId(vm.getId())) {
                if (nic.getRemoved() == null) {
                    byMac.put(nic.getMacAddress().toLowerCase(Locale.ROOT), nic);
                }
            }
            if (byMac.size() != snapshot.nics.size()) {
                throw refuse("the target VM has " + snapshot.nics.size() + " NIC(s), the CloudStack VM " + byMac.size());
            }
            for (ExternalVmConfiguration.Nic nic : snapshot.nics) {
                NicVO own = byMac.get(nic.mac.toLowerCase(Locale.ROOT));
                NetworkVO network = own == null ? null : networkDao.findById(own.getNetworkId());
                if (network == null) {
                    throw refuse("target NIC " + nic.mac + " matches no NIC of the CloudStack VM");
                }
                plan.nics.put(nic, network);
            }
        }
        return plan;
    }

    private void planVolumes(Plan plan, RehomeRequest request, boolean forRehome) {
        Map<String, String> catalog = catalog();
        Map<String, VolumeMove> moves = new LinkedHashMap<>();
        for (VolumeMove move : request.volumes) {
            if (moves.put(move.volumeUuid, move) != null) {
                throw refuse("volume " + move.volumeUuid + " is listed twice");
            }
        }
        List<VolumeVO> live = new ArrayList<>();
        for (VolumeVO volume : volumeDao.findByInstance(plan.vm.getId())) {
            if (volume.getRemoved() == null && volume.getState() != Volume.State.Destroy && volume.getState() != Volume.State.Expunging
                    && volume.getState() != Volume.State.Expunged) {
                live.add(volume);
            }
        }
        if (live.isEmpty()) {
            throw refuse("the VM has no volume");
        }
        if (!moves.isEmpty() || forRehome) {
            Set<String> uuids = new HashSet<>();
            for (VolumeVO v : live) {
                uuids.add(v.getUuid());
            }
            if (!uuids.equals(moves.keySet())) {
                throw refuse("the volume list must name exactly the VM's live volumes");
            }
        }
        for (VolumeVO volume : live) {
            VolumePlan vp = new VolumePlan();
            vp.volume = volume;
            StoragePoolVO source = volume.getPoolId() == null ? null : poolDao.findById(volume.getPoolId());
            if (source == null || !ExternalPrimaryDataStoreProvider.NAME.equals(source.getStorageProviderName()) || volume.getPath() == null) {
                throw refuse("volume " + volume.getUuid() + " is not on External storage");
            }
            if (!snapshotDao.listByVolumeId(volume.getId()).isEmpty()) {
                throw refuse("volume " + volume.getUuid() + " has snapshots at the source provider");
            }
            DiskOfferingVO own = diskOfferingDao.findByIdIncludingRemoved(volume.getDiskOfferingId());
            String offeringTier = tierOf(tags(own), catalog, "the disk offering of volume " + volume.getUuid());
            String poolTier = tierOf(poolDao.searchForStoragePoolTags(source.getId()), catalog, "the source storage of volume " + volume.getUuid());
            if (!offeringTier.equals(poolTier)) {
                throw refuse("volume " + volume.getUuid() + " is " + offeringTier + " by offering but " + poolTier + " by storage");
            }
            vp.tier = offeringTier;
            vp.oldPool = source.getUuid();
            vp.oldPath = volume.getPath();
            vp.oldOffering = own == null ? null : own.getUuid();
            VolumeMove move = moves.get(volume.getUuid());
            List<StoragePoolVO> pools = new ArrayList<>();
            if (forRehome) {
                ExternalVmConfiguration.Disk disk = null;
                // The provider snapshot is read after the volumes are planned only when the caller needs it; read it here once.
                if (plan.snapshot == null) {
                    plan.snapshot = adoption.snapshot(plan.target, plan.targetCluster, request.targetVmid);
                }
                for (ExternalVmConfiguration.Disk candidate : plan.snapshot.diskList) {
                    if (candidate.device.equals(move.providerDisk)) {
                        disk = candidate;
                    }
                }
                if (disk == null || disk.volumeId() == null || disk.sizeBytes == null) {
                    throw refuse("the target VM has no disk " + move.providerDisk + " with a volume and size");
                }
                if (disk.sizeBytes.longValue() != (volume.getSize() == null ? -1L : volume.getSize().longValue())) {
                    throw refuse("disk " + move.providerDisk + " is " + disk.sizeBytes + " bytes but volume " + volume.getUuid() + " is " + volume.getSize());
                }
                if (disk.root != (volume.getVolumeType() == Volume.Type.ROOT)) {
                    throw refuse("disk " + move.providerDisk + " and volume " + volume.getUuid() + " disagree on being the boot disk");
                }
                StoragePoolVO pool = null;
                for (StoragePoolVO p : poolDao.listByDataCenterId(plan.vm.getDataCenterId())) {
                    if (ExternalPrimaryDataStoreProvider.NAME.equals(p.getStorageProviderName()) && p.getRemoved() == null && disk.storage.equals(p.getPath())) {
                        pool = p;
                    }
                }
                if (pool == null) {
                    throw refuse("the storage " + disk.storage + " of disk " + move.providerDisk + " is not a registered External storage");
                }
                pools.add(pool);
                vp.disk = disk.device;
                vp.path = disk.volumeId();
                if (volumeDao.findByPoolIdAndPath(pool.getId(), vp.path) != null) {
                    throw refuse("the target disk " + vp.path + " is already recorded as a volume");
                }
            } else {
                for (StoragePoolVO p : poolDao.listByDataCenterId(plan.vm.getDataCenterId())) {
                    if (ExternalPrimaryDataStoreProvider.NAME.equals(p.getStorageProviderName()) && p.getRemoved() == null) {
                        pools.add(p);
                    }
                }
            }
            List<StoragePoolVO> fit = new ArrayList<>();
            for (StoragePoolVO p : pools) {
                if (p.getStatus() != StoragePoolStatus.Up || !inventory.reaches(p, plan.target.getClusterId(), forRehome)) {
                    continue;
                }
                String t;
                try {
                    t = tierOf(poolDao.searchForStoragePoolTags(p.getId()), catalog, "storage " + p.getName());
                } catch (InvalidParameterValueException e) {
                    if (forRehome) {
                        throw e;
                    }
                    continue;
                }
                if (t.equals(vp.tier)) {
                    if (forRehome && p.getCapacityBytes() > 0 && p.getCapacityBytes() - p.getUsedBytes() < volume.getSize()) {
                        throw refuse("storage " + p.getName() + " has no capacity for volume " + volume.getUuid());
                    }
                    fit.add(p);
                } else if (forRehome) {
                    throw refuse("target storage " + p.getName() + " is " + t + " but volume " + volume.getUuid() + " is " + vp.tier);
                }
            }
            if (fit.isEmpty()) {
                throw refuse("no Up External storage of the target cluster has the tier " + vp.tier + " of volume " + volume.getUuid());
            }
            vp.pool = fit.get(0);
            List<DiskOfferingVO> offerings = new ArrayList<>();
            for (DiskOfferingVO candidate : diskOfferingDao.listAllActiveAndNonComputeDiskOfferings()) {
                if (!candidate.isCustomized() && (volume.getSize() == null || candidate.getDiskSize() != volume.getSize().longValue())) {
                    continue;
                }
                List<String> poolTags = poolDao.searchForStoragePoolTags(fit.get(0).getId());
                if (tags(candidate).isEmpty() || !poolTags.containsAll(tags(candidate))) {
                    continue;
                }
                try {
                    if (!vp.tier.equals(tierOf(tags(candidate), catalog, "offering"))) {
                        continue;
                    }
                    accountService.checkAccess(plan.owner, candidate, dataCenterDao.findById(plan.vm.getDataCenterId()));
                } catch (RuntimeException e) {
                    continue;
                }
                offerings.add(candidate);
            }
            if (move != null && move.targetDiskOfferingId != null) {
                for (DiskOfferingVO candidate : offerings) {
                    if (candidate.getId() == move.targetDiskOfferingId) {
                        vp.offering = candidate;
                    }
                }
                if (vp.offering == null) {
                    throw refuse("disk offering " + move.targetDiskOfferingId + " is not an eligible " + vp.tier + " offering for the owner on that storage");
                }
            } else if (offerings.size() == 1) {
                vp.offering = offerings.get(0);
            } else {
                throw refuse(offerings.isEmpty() ? "no " + vp.tier + " disk offering is available to the owner on the target storage"
                        : "several " + vp.tier + " disk offerings are eligible for volume " + volume.getUuid() + "; choose one explicitly");
            }
            plan.volumes.add(vp);
        }
    }

    // ---- the rehome ----------------------------------------------------------------------------------------

    @Override
    public String providerCluster(long hostId) {
        HostVO host = hostDao.findById(hostId);
        if (host == null || host.getRemoved() != null || host.getHypervisorType() != HypervisorType.External) {
            throw refuse("the host is not an External host");
        }
        try {
            return AdoptionRegistry.canonicalCluster(hostDetails(host).get("proxmox_cluster"));
        } catch (RuntimeException e) {
            throw refuse("the host has no exact provider cluster identity");
        }
    }

    @Override
    public String adoptUnmanaged(long hostId, int vmid, long serviceOfferingId, long templateId, String accountName, long domainId,
            String name, boolean dryRun) {
        ExternalAdoptionResponse response = adoption.adopt(new NativeInstanceAdoption.Request(hostId, vmid, serviceOfferingId,
                templateId, accountName, domainId, name, null, dryRun));
        return dryRun ? null : response.getVmUuid();
    }

    @Override
    public RehomeResult rehome(RehomeRequest request) {
        if (request == null || request.volumes == null) {
            throw refuse("a request is required");
        }
        canonical(request.vmUuid);
        canonical(request.jobUuid);
        if (!request.disksFinalizedStandalone) {
            throw refuse("the final disks are not attested as standalone");
        }
        MigrationHoldService.Hold hold = holdService.get(request.vmId);
        if (hold == null || !hold.vmUuid.equals(request.vmUuid) || !hold.jobUuid.equals(request.jobUuid)) {
            throw refuse("the VM is not held by this job");
        }
        if (hold.isRehomed()) {
            return alreadyRehomed(request);
        }
        if (!hold.isHeld()) {
            throw refuse("the hold is still draining");
        }
        final Plan plan = plan(request, true);
        final ExternalVmConfiguration snapshot = plan.snapshot;
        final String manifest = NativeInstanceAdoption.manifest(snapshot, request.targetVmid, plan.owner, plan.domainUuid, plan.nics);
        final String hash = NativeInstanceAdoption.sha256(manifest);
        return inTransaction(() -> commit(request, plan, manifest, hash));
    }

    /** One CloudStack database transaction. Overridden by unit tests, which have no database. */
    protected <T> T inTransaction(java.util.function.Supplier<T> work) {
        return Transaction.execute((TransactionCallback<T>) status -> work.get());
    }

    /** The VM's new placement. Written directly: a state transition would be refused by the hold, which this transaction owns. */
    protected void updatePlacement(VMInstanceVO vm, HostVO target, boolean running) {
        try (PreparedStatement s = TransactionLegacy.currentTxn().getConnection().prepareStatement(
                "UPDATE vm_instance SET host_id=?,last_host_id=?,pod_id=?,power_host=? WHERE id=? AND uuid=?")) {
            if (running) {
                s.setLong(1, target.getId());
            } else {
                s.setObject(1, null);
            }
            s.setLong(2, target.getId());
            s.setLong(3, target.getPodId());
            s.setLong(4, target.getId());
            s.setLong(5, vm.getId());
            s.setString(6, vm.getUuid());
            if (s.executeUpdate() != 1) {
                throw refuse("the VM placement could not be updated");
            }
        } catch (java.sql.SQLException e) {
            throw new com.cloud.utils.exception.CloudRuntimeException("Rehome placement update failed", e);
        }
    }

    private static void canonical(String uuid) {
        try {
            if (!java.util.UUID.fromString(uuid).toString().equals(uuid)) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException e) {
            throw refuse("canonical UUIDs are required");
        }
    }

    private RehomeResult alreadyRehomed(RehomeRequest request) {
        VMInstanceVO vm = vmDao.findById(request.vmId);
        HostVO target = hostDao.findById(request.targetHostId);
        if (vm == null || target == null) {
            throw refuse("the VM or target host is gone");
        }
        String cluster = hostDetails(target).get("proxmox_cluster");
        if (!Integer.toString(request.targetVmid).equals(alias(vm.getId(), "proxmox_vmid")) || cluster == null || !cluster.equals(alias(vm.getId(), "proxmox_cluster"))) {
            throw refuse("the VM was rehomed to a different target");
        }
        return new RehomeResult(vm.getUuid(), cluster, hostDetails(target).get("node"), request.targetVmid, alias(vm.getId(), "adopt_claim_id"),
                Integer.parseInt(alias(vm.getId(), "adopt_claim_generation")), true, List.of());
    }

    private RehomeResult commit(RehomeRequest request, Plan plan, String manifest, String hash) {
        holds.lockHeldForRehome(request.vmId, request.vmUuid, request.jobUuid);
        VMInstanceVO vm = vmDao.lockRow(request.vmId, true);
        if (vm == null || !vm.getUuid().equals(request.vmUuid) || vm.getState() != plan.vm.getState()
                || !plan.oldVmid.equals(alias(vm.getId(), "proxmox_vmid")) || !java.util.Objects.equals(plan.recordedCluster, alias(vm.getId(), "proxmox_cluster"))
                || !java.util.Objects.equals(plan.oldClaimId, alias(vm.getId(), "adopt_claim_id"))) {
            throw refuse("the VM record changed since the plan was made");
        }
        AdoptionRegistry registry = registry();
        if (plan.oldClaimId != null) {
            registry.tombstoneForRehome(plan.oldClaimId, Integer.parseInt(plan.oldGeneration), vm.getUuid(), vm.getInstanceName());
        }
        AdoptionRegistry.Reservation claim = registry.reserve(plan.targetCluster, plan.targetNode, request.targetVmid, manifest, hash);

        Map<String, String> before = new TreeMap<>();
        for (String key : IDENTITY) {
            for (String prefix : PREFIXES) {
                VMInstanceDetailVO row = detailsDao.findDetail(vm.getId(), prefix + key);
                if (row != null) {
                    before.put(prefix + key, row.getValue());
                    detailsDao.removeDetail(vm.getId(), prefix + key);
                }
            }
        }
        Map<String, String> after = new LinkedHashMap<>();
        after.put("proxmox_vmid", Integer.toString(request.targetVmid));
        after.put("External:proxmox_vmid", Integer.toString(request.targetVmid));
        after.put("External:proxmox_cluster", plan.targetCluster);
        after.put("External:adopt_existing", "true");
        after.put("External:adopt_claim_id", claim.claimId);
        after.put("External:adopt_claim_generation", Integer.toString(claim.generation));
        after.put("External:adopt_manifest_sha256", hash);
        after.put("External:adopt_manifest_json", manifest);
        for (Map.Entry<String, String> e : after.entrySet()) {
            detailsDao.addDetail(vm.getId(), e.getKey(), e.getValue(), true);
        }

        boolean running = vm.getState() == VirtualMachine.State.Running;
        updatePlacement(vm, plan.target, running);

        List<String> moved = new ArrayList<>();
        for (VolumePlan vp : plan.volumes) {
            volumeSync.repoint(vp.volume, vp.pool, vp.offering, vp.path, vp.disk);
            moved.add(vp.volume.getUuid() + " pool=" + vp.pool.getUuid() + " path=" + vp.path + " tier=" + vp.tier + " offering=" + vp.offering.getUuid());
        }

        registry.bind(claim, vm.getUuid(), vm.getInstanceName());
        AdoptionRegistry.Identity identity = new AdoptionRegistry.Identity(claim.claimId, claim.generation, plan.targetCluster, request.targetVmid,
                hash, vm.getUuid(), vm.getInstanceName());
        registry.activate(identity, verifier.forAdoption(row -> {
            ExternalVmConfiguration again = adoption.snapshot(plan.target, plan.targetCluster, request.targetVmid,
                    Math.min(NativeInstanceAdoption.IN_TRANSACTION_READ_WAIT, AgentManager.Wait.value()));
            if (!plan.snapshot.configDigest.equals(again.configDigest) || !plan.snapshot.power.equals(again.power) || !plan.snapshot.node.equals(again.node)) {
                throw new AdoptionRegistry.Conflict("the target VM changed during the rehome; try again");
            }
            return again;
        }));

        // Readback of what this transaction wrote, before it can commit.
        for (Map.Entry<String, String> e : after.entrySet()) {
            VMInstanceDetailVO row = detailsDao.findDetail(vm.getId(), e.getKey());
            if (row == null || !e.getValue().equals(row.getValue())) {
                throw refuse("readback of " + e.getKey() + " failed");
            }
        }
        for (VolumePlan vp : plan.volumes) {
            VolumeVO read = volumeDao.findById(vp.volume.getId());
            if (read == null || read.getPoolId() != vp.pool.getId() || !vp.path.equals(read.getPath()) || read.getDiskOfferingId() != vp.offering.getId()
                    || read.getInstanceId() == null || read.getInstanceId() != vm.getId()) {
                throw refuse("readback of volume " + vp.volume.getUuid() + " failed");
            }
        }
        VMInstanceVO read = vmDao.findById(vm.getId());
        if (read == null || !read.getUuid().equals(vm.getUuid()) || read.getAccountId() != vm.getAccountId() || !read.getInstanceName().equals(vm.getInstanceName())
                || !java.util.Objects.equals(read.getLastHostId(), plan.target.getId()) || (running && !java.util.Objects.equals(read.getHostId(), plan.target.getId()))) {
            throw refuse("readback of the VM placement failed");
        }

        Map<String, Object> audit = new TreeMap<>();
        audit.put("old_details", before);
        audit.put("old_claim_id", plan.oldClaimId);
        audit.put("old_claim_generation", plan.oldGeneration);
        audit.put("old_cluster", plan.oldCluster);
        audit.put("old_vmid", plan.oldVmid);
        audit.put("new_claim_id", claim.claimId);
        audit.put("volumes", moved);
        String json;
        try {
            json = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true).writeValueAsString(audit);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        holds.markRehomed(request.vmId, request.vmUuid, request.jobUuid, json);
        return new RehomeResult(vm.getUuid(), plan.targetCluster, plan.targetNode, request.targetVmid, claim.claimId, claim.generation, false, moved);
    }
}
