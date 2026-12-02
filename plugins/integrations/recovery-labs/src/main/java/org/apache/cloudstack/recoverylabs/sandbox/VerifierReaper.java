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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.time.Clock;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Deletes a verifier VM left behind by a run: the {@code verifier_vm} kind, and only that one (the restore lane owns {@code pve_vm}, core releases the
 * VLAN lease through {@code LabNetwork}). It stops the VM, deletes it with its disks and reads the delete back from {@code /cluster/resources}.
 */
public class VerifierReaper implements ResourceReaper {
    @Inject
    private TargetResolver targets;
    @Inject
    private PveApiFactory pve;
    private Clock clock = Clock.systemUTC();
    private PveVms.Sleeper sleeper = PveVms.REAL_SLEEPER;

    public VerifierReaper() {
    }

    public VerifierReaper(TargetResolver targets, PveApiFactory pve, Clock clock, PveVms.Sleeper sleeper) {
        this.targets = targets;
        this.pve = pve;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    @Override
    public boolean handles(ResourceKind kind) {
        return kind == ResourceKind.VERIFIER_VM;
    }

    @Override
    public boolean delete(ResourceRow row) {
        VerifierId id = VerifierId.parseExtRef(row.extRef, row.runId);
        TargetRef target = targets.byId(id.targetId);
        return deleteVerifier(new PveVms(pve.open(target), sleeper, clock), target, id);
    }

    /**
     * "Already gone" is success. Refuses a VMID outside the lab range, and a VM whose name is not exactly {@code rl-<run>-verifier}: this lane never
     * deletes anything it did not create, even when a stored reference is wrong.
     * @return true only when the VM is no longer listed
     */
    static boolean deleteVerifier(PveVms vms, TargetRef target, VerifierId id) {
        PveVms.VmInfo info = vms.find(id.vmid);
        if (info == null) {
            return true;
        }
        PveVms.requireLabVmid(target, id.vmid);
        if (!VerifierId.vmName(id.runId).equals(info.name)) {
            throw new CloudRuntimeException("Refusing to delete VM " + id.vmid + ": its name '" + info.name + "' is not " + VerifierId.vmName(id.runId));
        }
        return vms.deleteVm(id.node, id.vmid);
    }
}
