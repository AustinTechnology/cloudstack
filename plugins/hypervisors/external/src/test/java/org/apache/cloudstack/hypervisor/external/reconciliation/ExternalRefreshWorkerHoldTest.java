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
package org.apache.cloudstack.hypervisor.external.reconciliation;

import static org.junit.Assert.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.Test;

import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.dao.VMInstanceDao;

public class ExternalRefreshWorkerHoldTest {
    @Test
    public void periodicRefreshSkipsAHeldVm() throws Exception {
        ExternalRefreshWorker worker = new ExternalRefreshWorker();
        worker.vmDao = mock(VMInstanceDao.class);
        worker.migrationHoldService = mock(MigrationHoldService.class);
        worker.hostDao = mock(com.cloud.host.dao.HostDao.class);
        VMInstanceVO vm = mock(VMInstanceVO.class);
        when(vm.getId()).thenReturn(7L);
        when(vm.getUuid()).thenReturn("11111111-1111-4111-8111-111111111111");
        when(vm.getType()).thenReturn(VirtualMachine.Type.User);
        when(vm.getHypervisorType()).thenReturn(HypervisorType.External);
        when(vm.getState()).thenReturn(VirtualMachine.State.Running);
        when(vm.getInstanceName()).thenReturn("i-5-7-VM");
        when(worker.vmDao.findById(7L)).thenReturn(vm);
        when(worker.migrationHoldService.isHeld(7L)).thenReturn(true);
        assertFalse(worker.eligible(vm));
        verifyNoInteractions(worker.hostDao);
    }
}
