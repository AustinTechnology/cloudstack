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
package com.cloud.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.command.admin.vm.MigrateVMCmd;
import org.apache.cloudstack.api.command.user.backup.RestoreBackupCmd;
import org.apache.cloudstack.api.command.user.vm.RemoveIpFromVmNicCmd;
import org.apache.cloudstack.api.command.user.vm.DestroyVMCmd;
import org.apache.cloudstack.api.command.user.vm.ListVMsCmd;
import org.apache.cloudstack.api.command.user.vm.RebootVMCmd;
import org.apache.cloudstack.api.command.user.vm.StartVMCmd;
import org.apache.cloudstack.api.command.user.vm.StopVMCmd;
import org.apache.cloudstack.api.command.user.vm.UpdateVMCmd;
import org.apache.cloudstack.api.command.user.volume.AttachVolumeCmd;
import org.apache.cloudstack.api.command.user.volume.ResizeVolumeCmd;
import org.apache.cloudstack.backup.Backup;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import com.cloud.exception.InvalidParameterValueException;
import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.storage.Volume;
import com.cloud.utils.db.EntityManager;
import com.cloud.vm.MigrationHoldOwnerCmd;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.NicSecondaryIp;
import com.cloud.vm.VirtualMachine;

public class MigrationHoldApiGateTest {
    MigrationHoldService holds = Mockito.mock(MigrationHoldService.class);
    EntityManager entities = Mockito.mock(EntityManager.class);
    VirtualMachine external = Mockito.mock(VirtualMachine.class);
    VirtualMachine kvm = Mockito.mock(VirtualMachine.class);
    Volume volume = Mockito.mock(Volume.class);

    @Before
    public void setUp() {
        Mockito.when(external.getId()).thenReturn(7L);
        Mockito.when(external.getHypervisorType()).thenReturn(HypervisorType.External);
        Mockito.lenient().when(kvm.getId()).thenReturn(8L);
        Mockito.lenient().when(kvm.getHypervisorType()).thenReturn(HypervisorType.KVM);
        Mockito.when(entities.findById(VirtualMachine.class, 7L)).thenReturn(external);
        Mockito.lenient().when(entities.findById(VirtualMachine.class, 8L)).thenReturn(kvm);
        Mockito.when(holds.isHeld(7L)).thenReturn(true);
        Mockito.lenient().when(volume.getInstanceId()).thenReturn(7L);
        Mockito.lenient().when(entities.findById(Volume.class, 70L)).thenReturn(volume);
    }

    private void rejected(BaseCmd cmd) {
        try {
            MigrationHoldApiGate.check(holds, entities, cmd);
            fail(cmd.getClass().getSimpleName() + " was not rejected");
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("migration hold"));
        }
    }

    private static <T extends BaseCmd> T cmd(T cmd, String field, Object value) {
        ReflectionTestUtils.setField(cmd, field, value);
        return cmd;
    }

    @Test
    public void everyLifecycleCommandOnAHeldVmIsRejected() {
        rejected(cmd(new StartVMCmd(), "id", 7L));
        rejected(cmd(new StopVMCmd(), "id", 7L));
        rejected(cmd(new RebootVMCmd(), "id", 7L));
        rejected(cmd(new DestroyVMCmd(), "id", 7L));
        rejected(cmd(new MigrateVMCmd(), "virtualMachineId", 7L));
        rejected(cmd(new UpdateVMCmd(), "id", 7L)); // a synchronous command too
    }

    @Test
    public void volumeCommandsAreRejectedThroughTheVolumesVm() {
        rejected(cmd(new ResizeVolumeCmd(), "id", 70L));
        rejected(cmd(cmd(new AttachVolumeCmd(), "id", 70L), "virtualMachineId", 7L));
    }

    @Test
    public void backupRestoreAndSecondaryIpRemovalAreRejectedThroughTheirVm() {
        Backup backup = Mockito.mock(Backup.class);
        Mockito.when(backup.getVmId()).thenReturn(7L);
        Mockito.when(entities.findById(Backup.class, 90L)).thenReturn(backup);
        NicSecondaryIp ip = Mockito.mock(NicSecondaryIp.class);
        Mockito.when(ip.getVmId()).thenReturn(7L);
        Mockito.when(entities.findById(NicSecondaryIp.class, 91L)).thenReturn(ip);
        rejected(cmd(new RestoreBackupCmd(), "backupId", 90L));
        rejected(cmd(new RemoveIpFromVmNicCmd(), "id", 91L));
    }

    @Test
    public void aVmThatIsNotHeldIsNotAffected() {
        MigrationHoldApiGate.check(holds, entities, cmd(new StartVMCmd(), "id", 8L));
        Mockito.verify(holds, Mockito.never()).isHeld(8L); // only External VMs are looked up
    }

    @Test
    public void readsAreNeverBlocked() {
        MigrationHoldApiGate.check(holds, entities, new ListVMsCmd());
        assertTrue(MigrationHoldApiGate.isRead(new ListVMsCmd()));
        APICommand api = StartVMCmd.class.getAnnotation(APICommand.class);
        assertTrue(api.name().startsWith("start"));
    }

    @Test
    public void theMigrationOwnersCommandsAreExempt() {
        class OwnerCmd extends StartVMCmd implements MigrationHoldOwnerCmd {
        }
        MigrationHoldApiGate.check(holds, entities, cmd(new OwnerCmd(), "id", 7L));
    }

    @Test
    public void theVmIsFoundFromTypedParametersOnly() {
        Set<Long> ids = MigrationHoldApiGate.vmIds(entities, cmd(cmd(new AttachVolumeCmd(), "id", 70L), "virtualMachineId", 8L));
        assertEquals(Set.of(7L, 8L), ids);
    }

    @Test
    public void aHoldReadFailureRefusesTheCommand() {
        Mockito.when(holds.isHeld(7L)).thenThrow(new com.cloud.utils.exception.CloudRuntimeException("db down"));
        try {
            MigrationHoldApiGate.check(holds, entities, cmd(new StartVMCmd(), "id", 7L));
            fail("a store failure must not read as not held");
        } catch (com.cloud.utils.exception.CloudRuntimeException expected) {
            assertEquals("db down", expected.getMessage());
        }
    }
}
