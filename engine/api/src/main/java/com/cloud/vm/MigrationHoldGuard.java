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

import com.cloud.hypervisor.Hypervisor.HypervisorType;
import com.cloud.utils.exception.CloudRuntimeException;

/** One place for the "refuse while a migration hold exists" rule used by every write path. */
public final class MigrationHoldGuard {
    public static final String MESSAGE = "operation rejected: the VM is under a migration hold";

    private MigrationHoldGuard() {
    }

    /**
     * Only External VMs can be held. Spring injects the service into every production caller, so a null service
     * only occurs in unit tests that do not exercise holds. A store failure propagates and so refuses the write.
     */
    public static boolean isHeld(MigrationHoldService service, VirtualMachine vm) {
        return service != null && vm != null && HypervisorType.External.equals(vm.getHypervisorType()) && service.isHeld(vm.getId());
    }

    public static void require(MigrationHoldService service, VirtualMachine vm) {
        if (isHeld(service, vm)) {
            throw new CloudRuntimeException(MESSAGE);
        }
    }

    public static void requireById(MigrationHoldService service, long vmId) {
        if (service != null && service.isHeld(vmId)) {
            throw new CloudRuntimeException(MESSAGE);
        }
    }
}
