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
package org.apache.cloudstack.recoverylabs.spi;

import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;

/** Sandbox lane: one exclusive lab VLAN per run (DESIGN 6.1). Core records the lease in {@code rl_resource}; the lane owns the pool table. */
public interface LabNetwork {
    /** Takes a free VLAN. Throws when none is free. */
    VlanLease lease(RunRef run);

    /** Sets the VM's NIC tag to the lease's VLAN (VM powered off). */
    void attach(LabVmRef vm, VlanLease lease);

    /** Re-reads the VM config and throws unless every NIC carries the lab tag. The engine never powers a VM on after a failure here. */
    void verifyIsolated(LabVmRef vm, VlanLease lease);

    void release(VlanLease lease);

    /** Teardown failed: keep the VLAN out of the pool until an admin releases it, so a leftover VM never meets the next customer. */
    void quarantine(VlanLease lease, String reason);
}
