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
package org.apache.cloudstack.hypervisor.external.refresh;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.Test;

import com.cloud.exception.InvalidParameterValueException;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.dao.VMInstanceDao;

public class ExternalVmRefreshManagerHoldTest {
    @Test
    public void refreshOfAHeldVmIsRefusedBeforeAnyProviderRead() {
        ExternalVmRefreshManager manager = new ExternalVmRefreshManager();
        manager.vmDao = mock(VMInstanceDao.class);
        manager.migrationHoldService = mock(MigrationHoldService.class);
        manager.extensionsManager = mock(org.apache.cloudstack.framework.extensions.manager.ExtensionsManager.class);
        VMInstanceVO vm = mock(VMInstanceVO.class);
        when(vm.getId()).thenReturn(7L);
        when(manager.vmDao.findById(7L)).thenReturn(vm);
        when(manager.migrationHoldService.isHeld(7L)).thenReturn(true);
        try {
            manager.refresh(7L, false);
            fail();
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage().contains("migration hold"));
        }
        verifyNoInteractions(manager.extensionsManager);
    }
}
