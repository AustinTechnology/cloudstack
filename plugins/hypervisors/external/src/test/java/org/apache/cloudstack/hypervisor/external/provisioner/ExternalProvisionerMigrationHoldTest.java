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
package org.apache.cloudstack.hypervisor.external.provisioner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;

import com.cloud.agent.api.RebootCommand;
import com.cloud.agent.api.RunCustomActionAnswer;
import com.cloud.agent.api.RunCustomActionCommand;
import com.cloud.agent.api.StartCommand;
import com.cloud.agent.api.StopCommand;
import com.cloud.agent.api.PlugNicCommand;
import com.cloud.agent.api.UnPlugNicCommand;
import com.cloud.agent.api.VMSnapshotBaseCommand;
import com.cloud.agent.api.to.VirtualMachineTO;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.dao.VMInstanceDao;

/** Provider writes (the extension scripts) for a held VM are refused before anything is sent to the provider. */
public class ExternalProvisionerMigrationHoldTest {
    ExternalPathPayloadProvisioner provisioner;
    VMInstanceDao instances = mock(VMInstanceDao.class);
    MigrationHoldService holds = mock(MigrationHoldService.class);
    VirtualMachineTO to = mock(VirtualMachineTO.class);

    @Before
    public void setUp() {
        provisioner = spy(new ExternalPathPayloadProvisioner());
        provisioner.vmInstanceDao = instances;
        provisioner.migrationHoldService = holds;
        VMInstanceVO vm = mock(VMInstanceVO.class);
        when(vm.getId()).thenReturn(7L);
        when(instances.findByUuid("vm-uuid")).thenReturn(vm);
        when(instances.findVMByInstanceName("i-5-7-VM")).thenReturn(vm);
        when(to.getUuid()).thenReturn("vm-uuid");
        when(holds.isHeld(7L)).thenReturn(true);
    }

    private void nothingSent() {
        verify(provisioner, never()).getExtensionCheckedPath(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    public void startStopRebootAndExpungeAreRefused() {
        StartCommand start = mock(StartCommand.class);
        when(start.getVirtualMachine()).thenReturn(to);
        assertFalse(provisioner.startInstance("h", "ext", "path", start).getResult());
        StopCommand stop = mock(StopCommand.class);
        when(stop.getVirtualMachine()).thenReturn(to);
        assertEquals(ExternalPathPayloadProvisioner.HELD, provisioner.stopInstance("h", "ext", "path", stop).getDetails());
        assertFalse(provisioner.expungeInstance("h", "ext", "path", stop).getResult());
        RebootCommand reboot = mock(RebootCommand.class);
        when(reboot.getVirtualMachine()).thenReturn(to);
        assertFalse(provisioner.rebootInstance("h", "ext", "path", reboot).getResult());
        nothingSent();
    }

    @Test
    public void writeActionsAreRefusedButReadActionsAreNot() {
        for (String action : new String[] {"scale", "setha", "adddisk", "resizedisk", "movedisk", "deletedisk", "snapshotdisk", "attachiso"}) {
            RunCustomActionCommand cmd = new RunCustomActionCommand(action);
            cmd.setVmTO(to);
            RunCustomActionAnswer answer = provisioner.runCustomAction("h", "ext", "path", cmd);
            assertFalse(action, answer.getResult());
            assertEquals(action, ExternalPathPayloadProvisioner.HELD, answer.getDetails());
        }
        nothingSent();
        // getconfig is how the migration itself reads the VM; it still reaches the provider path check.
        RunCustomActionCommand read = new RunCustomActionCommand("getconfig");
        read.setVmTO(to);
        org.mockito.Mockito.doReturn(null).when(provisioner).getExtensionCheckedPath("ext", "path");
        org.mockito.Mockito.doReturn("not ready").when(provisioner).getExtensionConfigureError("ext", "h");
        assertEquals("not ready", provisioner.runCustomAction("h", "ext", "path", read).getDetails());
    }

    @Test
    public void nicIsoAndVmSnapshotChangesAreRefused() {
        PlugNicCommand plug = mock(PlugNicCommand.class);
        when(plug.getVmName()).thenReturn("i-5-7-VM");
        assertEquals(ExternalPathPayloadProvisioner.HELD, provisioner.plugInstanceNic("g", "ext", "path", plug).getDetails());
        UnPlugNicCommand unplug = mock(UnPlugNicCommand.class);
        when(unplug.getVmName()).thenReturn("i-5-7-VM");
        assertFalse(provisioner.unplugInstanceNic("g", "ext", "path", unplug).getResult());
        com.cloud.agent.api.CreateVMSnapshotCommand snapshot = mock(com.cloud.agent.api.CreateVMSnapshotCommand.class);
        when(snapshot.getVmName()).thenReturn("i-5-7-VM");
        assertFalse(provisioner.changeInstanceSnapshot("g", "ext", "path", (VMSnapshotBaseCommand) snapshot).getResult());
        org.apache.cloudstack.storage.command.AttachCommand attach = mock(org.apache.cloudstack.storage.command.AttachCommand.class);
        when(attach.getVmName()).thenReturn("i-5-7-VM");
        assertFalse(provisioner.attachInstanceIso("g", "ext", "path", attach).getResult());
        nothingSent();
    }

    @Test
    public void aVmThatIsNotHeldIsNotRefusedByTheHold() {
        when(holds.isHeld(7L)).thenReturn(false);
        StartCommand start = mock(StartCommand.class);
        when(start.getVirtualMachine()).thenReturn(to);
        org.mockito.Mockito.doReturn(null).when(provisioner).getExtensionCheckedPath("ext", "path");
        org.mockito.Mockito.doReturn("not ready").when(provisioner).getExtensionConfigureError("ext", "h");
        // It gets as far as the extension check, which is what the provisioner did before the hold existed.
        assertTrue(provisioner.startInstance("h", "ext", "path", start).getDetails().contains("not ready"));
    }
}
