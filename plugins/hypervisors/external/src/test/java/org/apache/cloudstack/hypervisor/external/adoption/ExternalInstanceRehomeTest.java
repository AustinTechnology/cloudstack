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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import org.apache.cloudstack.affinity.AffinityGroupVMMapVO;
import org.apache.cloudstack.affinity.AffinityGroupVO;
import org.apache.cloudstack.affinity.dao.AffinityGroupDao;
import org.apache.cloudstack.affinity.dao.AffinityGroupVMMapDao;
import org.apache.cloudstack.extension.Extension;
import org.apache.cloudstack.extension.ExtensionHelper;
import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.hypervisor.external.refresh.ExternalVmConfiguration;
import org.apache.cloudstack.hypervisor.external.storage.ExternalPrimaryDataStoreProvider;
import org.apache.cloudstack.hypervisor.external.storage.ExternalStorageInventory;
import org.apache.cloudstack.hypervisor.external.storage.ExternalVolumeSync;
import org.apache.cloudstack.storage.datastore.db.PrimaryDataStoreDao;
import org.apache.cloudstack.storage.datastore.db.StoragePoolVO;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;

import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.DomainVO;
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
import com.cloud.vm.ExternalInstanceRehomeService.RehomeRequest;
import com.cloud.vm.ExternalInstanceRehomeService.RehomeResult;
import com.cloud.vm.ExternalInstanceRehomeService.VolumeMove;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.MigrationHoldService.Hold;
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

/** The rehome's decisions and its ordering. The one-transaction atomicity itself is CloudStack's Transaction, not exercised here. */
public class ExternalInstanceRehomeTest {
    static final String VM_UUID = "11111111-1111-4111-8111-111111111111";
    static final String JOB = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static final String CATALOG = "{\"hv-ssd\":\"Standard SSD\",\"hv-prem\":\"Premium HDD\",\"pve-ssd\":\"Standard SSD\",\"pve-prem\":\"Premium HDD\",\"pve-hdd\":\"Standard HDD\"}";
    static final long GIB = 1024L * 1024 * 1024;

    ExternalInstanceRehome rehome;
    VMInstanceDao vmDao = mock(VMInstanceDao.class);
    VMInstanceDetailsDao detailsDao = mock(VMInstanceDetailsDao.class);
    HostDao hostDao = mock(HostDao.class);
    VolumeDao volumeDao = mock(VolumeDao.class);
    PrimaryDataStoreDao poolDao = mock(PrimaryDataStoreDao.class);
    DiskOfferingDao diskOfferingDao = mock(DiskOfferingDao.class);
    NicDao nicDao = mock(NicDao.class);
    NetworkDao networkDao = mock(NetworkDao.class);
    SnapshotDao snapshotDao = mock(SnapshotDao.class);
    VMSnapshotDao vmSnapshotDao = mock(VMSnapshotDao.class);
    UserVmDao userVmDao = mock(UserVmDao.class);
    AffinityGroupVMMapDao affinityMap = mock(AffinityGroupVMMapDao.class);
    AffinityGroupDao affinityGroupDao = mock(AffinityGroupDao.class);
    AccountService accountService = mock(AccountService.class);
    DomainDao domainDao = mock(DomainDao.class);
    ExtensionHelper extensionHelper = mock(ExtensionHelper.class);
    ExtensionsManager extensionsManager = mock(ExtensionsManager.class);
    NativeInstanceAdoption adoption = mock(NativeInstanceAdoption.class);
    NativeManagedAdoptionVerifier verifier = mock(NativeManagedAdoptionVerifier.class);
    ExternalVolumeSync volumeSync = mock(ExternalVolumeSync.class);
    ExternalStorageInventory inventory = mock(ExternalStorageInventory.class);
    ExternalMigrationHoldService holds = mock(ExternalMigrationHoldService.class);
    MigrationHoldService holdService = mock(MigrationHoldService.class);
    DataCenterDao dataCenterDao = mock(DataCenterDao.class);
    AdoptionRegistry registry = mock(AdoptionRegistry.class);

    VMInstanceVO vm = mock(VMInstanceVO.class);
    HostVO source = mock(HostVO.class);
    HostVO target = mock(HostVO.class);
    StoragePoolVO sourcePool = mock(StoragePoolVO.class);
    StoragePoolVO targetPool = mock(StoragePoolVO.class);
    VolumeVO volume = mock(VolumeVO.class);
    VolumeVO repointed = mock(VolumeVO.class);
    DiskOfferingVO sourceOffering = mock(DiskOfferingVO.class);
    DiskOfferingVO targetOffering = mock(DiskOfferingVO.class);
    Account owner = mock(Account.class);
    NetworkVO network = mock(NetworkVO.class);
    UserVmVO plain = mock(UserVmVO.class);

    Map<String, String> details = new TreeMap<>();
    String catalog = CATALOG;
    boolean placed;
    boolean volumeMoved;
    long repointedOffering = 12L;
    String targetSnapshot;
    Hold hold;
    int transactions;
    List<String> targetTags = new ArrayList<>(List.of("pve-ssd"));
    List<DiskOfferingVO> eligible = new ArrayList<>();

    static String snapshot(String power, String disk, long size, String mac) {
        return "{\"status\":\"success\",\"identity\":{\"cluster\":\"pve-lab\",\"vmid\":101,\"name\":\"gcrds01\",\"node\":\"pve2\"},\"power\":\"" + power + "\","
                + "\"config_digest\":\"0123456789012345678901234567890123456789\",\"cpus\":2,\"memory_mb\":4096,\"agent_available\":true,"
                + "\"nics\":[{\"device_id\":0,\"mac\":\"" + mac + "\",\"bridge\":\"vmbr1\",\"vlan\":100,\"ip_addresses\":[]}],"
                + "\"disks\":[{\"device\":\"" + disk + "\",\"storage\":\"rbd-ssd\",\"volume\":\"vm-101-disk-0\",\"size_bytes\":" + size + ",\"root\":true}]}";
    }

    @Before
    public void setUp() throws Exception {
        rehome = new ExternalInstanceRehome() {
            @Override AdoptionRegistry registry() { return registry; }
            @Override String catalogJson() { return catalog; }
            @Override protected <T> T inTransaction(Supplier<T> work) { transactions++; return work.get(); }
            @Override protected void updatePlacement(VMInstanceVO v, HostVO t, boolean running) { placed = true; }
        };
        rehome.vmDao = vmDao; rehome.userVmDao = userVmDao; rehome.detailsDao = detailsDao; rehome.hostDao = hostDao; rehome.volumeDao = volumeDao;
        rehome.poolDao = poolDao; rehome.diskOfferingDao = diskOfferingDao; rehome.nicDao = nicDao; rehome.networkDao = networkDao;
        rehome.snapshotDao = snapshotDao; rehome.vmSnapshotDao = vmSnapshotDao; rehome.affinityGroupVMMapDao = affinityMap;
        rehome.affinityGroupDao = affinityGroupDao; rehome.accountService = accountService; rehome.domainDao = domainDao;
        rehome.extensionHelper = extensionHelper; rehome.extensionsManager = extensionsManager; rehome.adoption = adoption;
        rehome.verifier = verifier; rehome.volumeSync = volumeSync; rehome.inventory = inventory; rehome.holds = holds;
        rehome.holdService = holdService; rehome.dataCenterDao = dataCenterDao;

        details.put("proxmox_vmid", "41");
        details.put("External:proxmox_vmid", "41");
        details.put("External:proxmox_cluster", "atclu01");
        details.put("External:adopt_claim_id", "99999999-9999-4999-8999-999999999999");
        details.put("External:adopt_claim_generation", "3");
        when(detailsDao.findDetails(anyLong(), anyString())).thenAnswer(i -> {
            String v = details.get(i.<String>getArgument(1));
            return v == null ? new ArrayList<VMInstanceDetailVO>() : new ArrayList<>(List.of(new VMInstanceDetailVO(7, i.getArgument(1), v, true)));
        });
        when(detailsDao.findDetail(anyLong(), anyString())).thenAnswer(i -> {
            String v = details.get(i.<String>getArgument(1));
            return v == null ? null : new VMInstanceDetailVO(7, i.getArgument(1), v, true);
        });
        doAnswer(i -> details.remove(i.<String>getArgument(1))).when(detailsDao).removeDetail(anyLong(), anyString());
        doAnswer(i -> details.put(i.<String>getArgument(1), i.<String>getArgument(2))).when(detailsDao).addDetail(anyLong(), anyString(), anyString(), anyBoolean());

        when(vm.getId()).thenReturn(7L);
        when(vm.getUuid()).thenReturn(VM_UUID);
        when(vm.getInstanceName()).thenReturn("i-5-7-VM");
        when(vm.getType()).thenReturn(VirtualMachine.Type.User);
        when(vm.getHypervisorType()).thenReturn(HypervisorType.External);
        when(vm.getState()).thenReturn(VirtualMachine.State.Running);
        when(vm.getDataCenterId()).thenReturn(1L);
        when(vm.getAccountId()).thenReturn(5L);
        when(vm.getHostId()).thenAnswer(i -> placed ? 20L : 10L);
        when(vm.getLastHostId()).thenAnswer(i -> placed ? 20L : 10L);
        when(vmDao.findById(7L)).thenReturn(vm);
        when(vmDao.lockRow(7L, true)).thenReturn(vm);

        for (HostVO h : new HostVO[] {source, target}) {
            when(h.getHypervisorType()).thenReturn(HypervisorType.External);
            when(h.getDataCenterId()).thenReturn(1L);
        }
        when(source.getId()).thenReturn(10L);
        when(source.getClusterId()).thenReturn(1L);
        when(target.getId()).thenReturn(20L);
        when(target.getClusterId()).thenReturn(2L);
        when(target.getPodId()).thenReturn(3L);
        when(hostDao.findById(10L)).thenReturn(source);
        when(hostDao.findById(20L)).thenReturn(target);
        when(extensionsManager.getExternalAccessDetails(source, null)).thenReturn(Map.of("host", Map.of("proxmox_cluster", "atclu01", "node", "hv1")));
        when(extensionsManager.getExternalAccessDetails(target, null)).thenReturn(Map.of("host", Map.of("proxmox_cluster", "pve-lab", "node", "pve2",
                "native_adoption_lifecycle", "true", "native_adoption_status", "true", "network_bridge", "vmbr1")));
        Extension extension = mock(Extension.class);
        when(extension.getId()).thenReturn(5L);
        when(extensionHelper.getExtensionForCluster(2L)).thenReturn(extension);
        when(extensionHelper.isInstanceGetConfigSupported(5L)).thenReturn(true);

        when(vmSnapshotDao.findByVm(7L)).thenReturn(new ArrayList<>());
        when(plain.getIsoId()).thenReturn(null); // a Mockito mock answers 0 for a Long
        when(userVmDao.findById(7L)).thenReturn(plain);
        when(vm.getBackupOfferingId()).thenReturn(null);
        when(affinityMap.listByInstanceId(7L)).thenReturn(new ArrayList<>());
        when(accountService.getAccount(5L)).thenReturn(owner);
        when(owner.getType()).thenReturn(Account.Type.NORMAL);
        when(owner.getAccountName()).thenReturn("acme");
        when(owner.getDomainId()).thenReturn(2L);
        DomainVO domain = mock(DomainVO.class);
        when(domain.getUuid()).thenReturn("dddddddd-dddd-4ddd-8ddd-dddddddddddd");
        when(domainDao.findById(2L)).thenReturn(domain);
        when(dataCenterDao.findById(1L)).thenReturn(mock(DataCenterVO.class));

        when(sourcePool.getId()).thenReturn(1L);
        when(sourcePool.getUuid()).thenReturn("pool-hv");
        when(sourcePool.getPath()).thenReturn("vDisk1");
        when(sourcePool.getStorageProviderName()).thenReturn(ExternalPrimaryDataStoreProvider.NAME);
        when(poolDao.findById(1L)).thenReturn(sourcePool);
        when(poolDao.searchForStoragePoolTags(1L)).thenReturn(List.of("hv-ssd"));
        when(targetPool.getId()).thenReturn(2L);
        when(targetPool.getUuid()).thenReturn("pool-pve");
        when(targetPool.getName()).thenReturn("ext-ssd");
        when(targetPool.getPath()).thenReturn("rbd-ssd");
        when(targetPool.getStorageProviderName()).thenReturn(ExternalPrimaryDataStoreProvider.NAME);
        when(targetPool.getStatus()).thenReturn(StoragePoolStatus.Up);
        when(poolDao.searchForStoragePoolTags(2L)).thenAnswer(i -> targetTags);
        when(poolDao.listByDataCenterId(1L)).thenReturn(List.of(sourcePool, targetPool));
        when(inventory.reaches(any(StoragePoolVO.class), anyLong(), anyBoolean())).thenAnswer(i -> i.getArgument(0) == targetPool);

        when(sourceOffering.getId()).thenReturn(11L);
        when(sourceOffering.getUuid()).thenReturn("off-hv");
        when(sourceOffering.getTagsArray()).thenReturn(new String[] {"hv-ssd"});
        when(diskOfferingDao.findByIdIncludingRemoved(11L)).thenReturn(sourceOffering);
        when(targetOffering.getId()).thenReturn(12L);
        when(targetOffering.getUuid()).thenReturn("off-pve");
        when(targetOffering.getTagsArray()).thenReturn(new String[] {"pve-ssd"});
        when(targetOffering.isCustomized()).thenReturn(true);
        eligible.add(targetOffering);
        when(diskOfferingDao.listAllActiveAndNonComputeDiskOfferings()).thenAnswer(i -> eligible);

        when(volume.getId()).thenReturn(70L);
        when(volume.getUuid()).thenReturn("vol-70");
        when(volume.getPoolId()).thenReturn(1L);
        when(volume.getPath()).thenReturn("vDisk1:Hyper-V/GCRDS01/GCRDS01.vhdx");
        when(volume.getDiskOfferingId()).thenReturn(11L);
        when(volume.getSize()).thenReturn(10 * GIB);
        when(volume.getVolumeType()).thenReturn(Volume.Type.ROOT);
        when(volume.getState()).thenReturn(Volume.State.Ready);
        when(volume.getInstanceId()).thenReturn(7L);
        when(repointed.getId()).thenReturn(70L);
        when(repointed.getPoolId()).thenReturn(2L);
        when(repointed.getPath()).thenReturn("rbd-ssd:vm-101-disk-0");
        when(repointed.getDiskOfferingId()).thenAnswer(i -> repointedOffering);
        when(repointed.getInstanceId()).thenReturn(7L);
        when(volumeDao.findByInstance(7L)).thenReturn(List.of(volume));
        when(volumeDao.findById(70L)).thenAnswer(i -> volumeMoved ? repointed : volume);
        when(snapshotDao.listByVolumeId(70L)).thenReturn(new ArrayList<>());
        doAnswer(i -> { volumeMoved = true; repointedOffering = i.<DiskOfferingVO>getArgument(2).getId(); return null; }).when(volumeSync).repoint(any(), any(), any(), anyString(), anyString());

        NicVO nic = mock(NicVO.class);
        when(nic.getMacAddress()).thenReturn("02:00:00:00:00:01");
        when(nic.getNetworkId()).thenReturn(9L);
        when(nicDao.listByVmId(7L)).thenReturn(List.of(nic));
        when(networkDao.findById(9L)).thenReturn(network);

        targetSnapshot = snapshot("running", "scsi0", 10 * GIB, "02:00:00:00:00:01");
        when(adoption.snapshot(any(HostVO.class), anyString(), anyInt())).thenAnswer(i -> ExternalVmConfiguration.parse(targetSnapshot));

        hold = new Hold(7L, VM_UUID, JOB, true, "held");
        when(holdService.get(7L)).thenAnswer(i -> hold);
        when(registry.idleStamp(VM_UUID)).thenReturn("3/2026");
        when(registry.reserve(anyString(), anyString(), anyInt(), anyString(), anyString())).thenAnswer(i -> new AdoptionRegistry.Reservation(
                "cccccccc-cccc-4ccc-8ccc-cccccccccccc", 1, i.getArgument(0), i.getArgument(1), i.getArgument(2), i.getArgument(4), i.getArgument(3)));
    }

    RehomeRequest request() {
        return new RehomeRequest(7L, VM_UUID, JOB, 20L, 101, true, List.of(new VolumeMove("vol-70", "scsi0", null)));
    }

    void refused(RehomeRequest request, String fragment) {
        try {
            rehome.rehome(request);
            fail("expected refusal containing: " + fragment);
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(fragment));
        }
        verify(holds, never()).markRehomed(anyLong(), anyString(), anyString(), anyString());
        verify(registry, never()).tombstoneForRehome(anyString(), anyInt(), anyString(), anyString());
        verify(volumeSync, never()).repoint(any(), any(), any(), anyString(), anyString());
    }

    // ---- the move --------------------------------------------------------------------------------------------

    @Test
    public void movesTheVmInPlaceAndMarksRehomedLast() {
        RehomeResult result = rehome.rehome(request());
        assertEquals(VM_UUID, result.vmUuid);
        assertEquals("pve-lab", result.targetCluster);
        assertEquals("pve2", result.targetNode);
        assertEquals(101, result.targetVmid);
        assertFalse(result.alreadyRehomed);
        assertEquals(1, transactions);
        assertTrue(placed);
        // The target is named after the instance itself, so the unmapped check must exclude this VM.
        verify(adoption).requireUnmapped("pve-lab", 101, ExternalVmConfiguration.parse(targetSnapshot).name, 7L);
        // The provider identity now names the Proxmox VM; the Hyper-V one is gone.
        assertEquals("101", details.get("proxmox_vmid"));
        assertEquals("101", details.get("External:proxmox_vmid"));
        assertEquals("pve-lab", details.get("External:proxmox_cluster"));
        assertEquals("cccccccc-cccc-4ccc-8ccc-cccccccccccc", details.get("External:adopt_claim_id"));
        assertEquals("1", details.get("External:adopt_claim_generation"));
        assertEquals("true", details.get("External:adopt_existing"));
        InOrder order = inOrder(holds, registry, volumeSync);
        order.verify(holds).lockHeldForRehome(7L, VM_UUID, JOB);
        order.verify(registry).tombstoneForRehome("99999999-9999-4999-8999-999999999999", 3, VM_UUID, "i-5-7-VM");
        order.verify(registry).reserve(eq("pve-lab"), eq("pve2"), eq(101), anyString(), anyString());
        order.verify(volumeSync).repoint(eq(volume), eq(targetPool), eq(targetOffering), eq("rbd-ssd:vm-101-disk-0"), eq("scsi0"));
        order.verify(registry).bind(any(), eq(VM_UUID), eq("i-5-7-VM"));
        order.verify(registry).activate(any(), any());
        order.verify(holds).markRehomed(eq(7L), eq(VM_UUID), eq(JOB), anyString());
        // The hold is not released by the rehome.
        verify(holdService, never()).releaseAfterRehome(anyLong(), anyString(), anyString());
    }

    @Test
    public void aStoppedVmStaysStoppedAndHasNoHost() {
        when(vm.getState()).thenReturn(VirtualMachine.State.Stopped);
        targetSnapshot = snapshot("stopped", "scsi0", 10 * GIB, "02:00:00:00:00:01");
        when(vm.getHostId()).thenAnswer(i -> placed ? null : 10L);
        rehome.rehome(request());
        verify(holds).markRehomed(eq(7L), eq(VM_UUID), eq(JOB), anyString());
    }

    @Test
    public void lostReplyAfterCommitIsIdempotent() {
        rehome.rehome(request());
        hold = new Hold(7L, VM_UUID, JOB, true, "rehomed");
        RehomeResult again = rehome.rehome(request());
        assertTrue(again.alreadyRehomed);
        assertEquals(101, again.targetVmid);
        assertEquals(1, transactions); // no second move
        verify(holds).markRehomed(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    public void rehomedToADifferentTargetIsRefusedOnReplay() {
        rehome.rehome(request());
        hold = new Hold(7L, VM_UUID, JOB, true, "rehomed");
        refusedReplay(new RehomeRequest(7L, VM_UUID, JOB, 20L, 102, true, request().volumes));
    }

    private void refusedReplay(RehomeRequest request) {
        try {
            rehome.rehome(request);
            fail();
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage().contains("different target"));
        }
    }

    @Test
    public void crashMidRehomeNeverMarksRehomedAndALaterRetryCompletes() {
        doThrow(new IllegalStateException("management server died")).when(registry).activate(any(), any());
        try {
            rehome.rehome(request());
            fail();
        } catch (IllegalStateException expected) {
            // the transaction is rolled back by CloudStack; the hold was not touched
        }
        verify(holds, never()).markRehomed(anyLong(), anyString(), anyString(), anyString());
        verify(holdService, never()).releaseAfterRehome(anyLong(), anyString(), anyString());
        verify(holdService, never()).releaseAfterRollback(anyLong(), anyString(), anyString(), anyBoolean(), anyBoolean());
        // The database rollback also undid the detail changes; model it, then retry.
        details.clear();
        details.put("proxmox_vmid", "41");
        details.put("External:proxmox_vmid", "41");
        details.put("External:proxmox_cluster", "atclu01");
        details.put("External:adopt_claim_id", "99999999-9999-4999-8999-999999999999");
        details.put("External:adopt_claim_generation", "3");
        placed = false;
        volumeMoved = false;
        org.mockito.Mockito.reset(registry);
        when(registry.idleStamp(VM_UUID)).thenReturn("3/2026");
        when(registry.reserve(anyString(), anyString(), anyInt(), anyString(), anyString())).thenAnswer(i -> new AdoptionRegistry.Reservation(
                "cccccccc-cccc-4ccc-8ccc-cccccccccccc", 1, i.getArgument(0), i.getArgument(1), i.getArgument(2), i.getArgument(4), i.getArgument(3)));
        assertFalse(rehome.rehome(request()).alreadyRehomed);
    }

    @Test
    public void verificationFailureBeforeCommitAbortsAndDoesNotMark() {
        // A readback mismatch: the volume is not where the transaction put it (the repoint did not take effect).
        doAnswer(i -> null).when(volumeSync).repoint(any(), any(), any(), anyString(), anyString());
        try {
            rehome.rehome(request());
            fail();
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("readback of volume"));
        }
        verify(holds, never()).markRehomed(anyLong(), anyString(), anyString(), anyString());
    }

    // ---- refusals --------------------------------------------------------------------------------------------

    @Test
    public void refusesWithoutTheStandaloneAttestation() {
        refused(new RehomeRequest(7L, VM_UUID, JOB, 20L, 101, false, request().volumes), "standalone");
        assertEquals(0, transactions);
    }

    @Test
    public void refusesWhenTheVmIsNotHeldByThisJob() {
        hold = null;
        refused(request(), "not held by this job");
        hold = new Hold(7L, VM_UUID, "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", true, "held");
        refused(request(), "not held by this job");
        hold = new Hold(7L, VM_UUID, JOB, true, "draining");
        refused(request(), "still draining");
    }

    @Test
    public void refusesTheWrongVm() {
        when(vm.getUuid()).thenReturn("33333333-3333-4333-8333-333333333333");
        refused(request(), "does not exist with this UUID");
        when(vm.getUuid()).thenReturn(VM_UUID);
        when(vm.getHypervisorType()).thenReturn(HypervisorType.KVM);
        refused(request(), "External user VM");
    }

    @Test
    public void refusesWhenThePowerStatesDiffer() {
        targetSnapshot = snapshot("stopped", "scsi0", 10 * GIB, "02:00:00:00:00:01");
        refused(request(), "is stopped but the CloudStack VM is running");
    }

    @Test
    public void refusesWhenTheNicsDiffer() {
        targetSnapshot = snapshot("running", "scsi0", 10 * GIB, "02:00:00:00:00:99");
        refused(request(), "matches no NIC");
    }

    @Test
    public void refusesWhenTheDiskSizeDiffers() {
        targetSnapshot = snapshot("running", "scsi0", 12 * GIB, "02:00:00:00:00:01");
        refused(request(), "bytes but volume");
    }

    @Test
    public void refusesWhenTheVolumeListIsNotExactlyTheVmsVolumes() {
        refused(new RehomeRequest(7L, VM_UUID, JOB, 20L, 101, true, List.of()), "exactly the VM's live volumes");
        refused(new RehomeRequest(7L, VM_UUID, JOB, 20L, 101, true, List.of(new VolumeMove("vol-70", "scsi0", null), new VolumeMove("vol-71", "scsi1", null))), "exactly");
    }

    @Test
    public void refusesWhenTheOldClaimIsBusy() {
        when(registry.idleStamp(VM_UUID)).thenReturn(null);
        refused(request(), "not managed and idle");
    }

    @Test
    public void refusesTheCurrentProviderClusterAsTarget() {
        when(extensionsManager.getExternalAccessDetails(target, null)).thenReturn(Map.of("host", Map.of("proxmox_cluster", "atclu01", "node", "pve2",
                "native_adoption_lifecycle", "true", "native_adoption_status", "true")));
        refused(request(), "current provider cluster");
    }

    // ---- storage tiers -----------------------------------------------------------------------------------------

    @Test
    public void refusesStorageOfAnotherTier() {
        targetTags.clear();
        targetTags.add("pve-prem"); // Premium HDD for a Standard SSD volume
        refused(request(), "is Premium HDD but volume vol-70 is Standard SSD");
    }

    @Test
    public void refusesWithoutACatalogOrWithATagOutsideIt() {
        catalog = "";
        refused(request(), "catalog");
        catalog = "{\"hv-ssd\":\"Fast\"}";
        refused(request(), "catalog is not a JSON object");
        catalog = "{\"pve-ssd\":\"Standard SSD\"}"; // source tags unmapped: its tier is missing, never guessed from a name
        refused(request(), "has no tier tag in the catalog");
    }

    @Test
    public void refusesConflictingTiersOfOneVolume() {
        when(sourceOffering.getTagsArray()).thenReturn(new String[] {"hv-ssd", "hv-prem"});
        refused(request(), "conflicting tier tags");
    }

    @Test
    public void refusesWhenOfferingAndStorageTiersOfTheSourceDisagree() {
        when(poolDao.searchForStoragePoolTags(1L)).thenReturn(List.of("hv-prem"));
        refused(request(), "by offering but");
    }

    @Test
    public void severalEligibleOfferingsNeedAnExplicitChoiceAndOnlyAnEligibleOneIsAccepted() {
        DiskOfferingVO second = mock(DiskOfferingVO.class);
        when(second.getId()).thenReturn(13L);
        when(second.getUuid()).thenReturn("off-pve-2");
        when(second.getTagsArray()).thenReturn(new String[] {"pve-ssd"});
        when(second.isCustomized()).thenReturn(true);
        eligible.add(second);
        refused(request(), "choose one explicitly");
        refused(new RehomeRequest(7L, VM_UUID, JOB, 20L, 101, true, List.of(new VolumeMove("vol-70", "scsi0", 99L))), "not an eligible Standard SSD offering");
        rehome.rehome(new RehomeRequest(7L, VM_UUID, JOB, 20L, 101, true, List.of(new VolumeMove("vol-70", "scsi0", 13L))));
        verify(volumeSync).repoint(eq(volume), eq(targetPool), eq(second), anyString(), anyString());
    }

    @Test
    public void anOfferingOfAnotherTierIsNeverEligible() {
        DiskOfferingVO premium = mock(DiskOfferingVO.class);
        when(premium.getId()).thenReturn(14L);
        when(premium.getTagsArray()).thenReturn(new String[] {"pve-prem"});
        when(premium.isCustomized()).thenReturn(true);
        eligible.clear();
        eligible.add(premium);
        refused(request(), "no Standard SSD disk offering");
    }

    @Test
    public void tierOfNeedsExactlyOneCanonicalTier() {
        Map<String, String> c = Map.of("a", "Standard SSD", "b", "Standard SSD", "c", "Standard HDD");
        assertEquals("Standard SSD", ExternalInstanceRehome.tierOf(List.of("a", "b", "unrelated"), c, "x"));
        for (List<String> tags : List.of(List.<String>of(), List.of("unrelated"), List.of("a", "c"))) {
            try {
                ExternalInstanceRehome.tierOf(tags, c, "x");
                fail("accepted " + tags);
            } catch (InvalidParameterValueException expected) {
                assertTrue(expected.getMessage().contains("tier"));
            }
        }
    }

    // ---- unsupported cases, found before cutover ---------------------------------------------------------------------

    private void blockedBy(String fragment) {
        List<String> blockers = rehome.preflight(new RehomeRequest(7L, VM_UUID, JOB, 20L, 0, false, List.of()));
        assertEquals(blockers.toString(), 1, blockers.size());
        assertTrue(blockers.get(0), blockers.get(0).contains(fragment));
    }

    @Test
    public void preflightPassesForASupportedVmBeforeTheTargetExists() {
        assertEquals(List.of(), rehome.preflight(new RehomeRequest(7L, VM_UUID, JOB, 20L, 0, false, List.of())));
    }

    @Test
    public void preflightBlocksWhatCannotMove() {
        when(vmSnapshotDao.findByVm(7L)).thenReturn(new ArrayList<>(List.of(mock(com.cloud.vm.snapshot.VMSnapshotVO.class))));
        blockedBy("VM snapshots");
        when(vmSnapshotDao.findByVm(7L)).thenReturn(new ArrayList<>());

        UserVmVO withIso = mock(UserVmVO.class);
        when(withIso.getIsoId()).thenReturn(3L);
        when(userVmDao.findById(7L)).thenReturn(withIso);
        blockedBy("ISO");
        when(userVmDao.findById(7L)).thenReturn(plain);

        when(vm.getBackupOfferingId()).thenReturn(4L);
        blockedBy("backup offering");
        when(vm.getBackupOfferingId()).thenReturn(null);

        AffinityGroupVMMapVO map = mock(AffinityGroupVMMapVO.class);
        when(map.getAffinityGroupId()).thenReturn(8L);
        AffinityGroupVO group = mock(AffinityGroupVO.class);
        when(group.getType()).thenReturn("ExplicitDedication");
        when(affinityGroupDao.findById(8L)).thenReturn(group);
        when(affinityMap.listByInstanceId(7L)).thenReturn(new ArrayList<>(List.of(map)));
        blockedBy("explicit dedication");
        when(affinityMap.listByInstanceId(7L)).thenReturn(new ArrayList<>());

        when(snapshotDao.listByVolumeId(70L)).thenReturn(new ArrayList<>(List.of(mock(com.cloud.storage.SnapshotVO.class))));
        blockedBy("snapshots at the source provider");
        when(snapshotDao.listByVolumeId(70L)).thenReturn(new ArrayList<>());

        when(sourcePool.getStorageProviderName()).thenReturn("SomethingElse");
        blockedBy("not on External storage");
        when(sourcePool.getStorageProviderName()).thenReturn(ExternalPrimaryDataStoreProvider.NAME);

        when(vm.getState()).thenReturn(VirtualMachine.State.Migrating);
        blockedBy("running or stopped");
        when(vm.getState()).thenReturn(VirtualMachine.State.Running);

        when(inventory.reaches(any(StoragePoolVO.class), anyLong(), anyBoolean())).thenReturn(false);
        blockedBy("no Up External storage of the target cluster");
    }
}
