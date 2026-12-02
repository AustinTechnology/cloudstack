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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

/** DESIGN 6.1: exclusive lease per run, the NIC tag set while powered off, the isolation proof, quarantine. Over a scripted PVE stand-in. */
public class LabNetworkTest {
    private static LabVmRef ref(String node, int vmid) {
        LabVmRef r = new LabVmRef();
        r.node = node;
        r.vmid = String.valueOf(vmid);
        r.name = "rl-1-web01";
        return r;
    }

    private static void refused(Runnable r, String fragment) {
        try {
            r.run();
            fail("expected a refusal containing: " + fragment);
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(fragment));
        }
    }

    @Test
    public void everyRunGetsItsOwnVlanAndTheSameRunGetsTheSameOneBack() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        VlanLease a = net.lease(f.run(1));
        VlanLease b = net.lease(f.run(2));
        assertEquals(1100, a.vlan);
        assertEquals(1101, b.vlan);
        assertEquals("a repeated lease call is the same lease", 1100, net.lease(f.run(1)).vlan);
        assertEquals(1, f.vlans.listVlans("leased", null).stream().filter(v -> v.runId == 1).count());
    }

    @Test
    public void whenTheWholePoolIsTakenTheNextRunIsRefusedNotGivenASharedVlan() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        for (int i = 1; i <= 3; i++) {
            net.lease(f.run(i));
        }
        refused(() -> net.lease(f.run(4)), "No lab VLAN is free");
    }

    @Test
    public void aReleasedVlanIsLeasedAgain() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        VlanLease a = net.lease(f.run(1));
        net.release(a);
        assertEquals(1100, net.lease(f.run(2)).vlan);
        net.release(a);
        assertTrue("releasing a lease the run no longer holds frees nothing of the next run", f.vlans.holdsLease(2, 1100));
    }

    @Test
    public void releaseByRunAloneWorksBecauseCoreMayPassVlanZero() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        net.lease(f.run(1));
        net.release(new VlanLease(0, 1));
        assertEquals("free", f.vlans.findVlan(1100).state);
    }

    @Test
    public void aQuarantinedVlanIsNeverLeasedUntilAnAdminReleasesIt() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        VlanLease a = net.lease(f.run(1));
        net.quarantine(a, "teardown incomplete");
        assertEquals("quarantined", f.vlans.findVlan(1100).state);
        assertEquals("teardown incomplete", f.vlans.findVlan(1100).reason);
        assertEquals("the next run skips it", 1101, net.lease(f.run(2)).vlan);
        net.lease(f.run(3));
        refused(() -> net.lease(f.run(4)), "No lab VLAN is free");
        net.release(new VlanLease(1100, 1));
        assertEquals("the admin's release (purge) frees it", "free", f.vlans.findVlan(1100).state);
        assertEquals(1100, net.lease(f.run(4)).vlan);
    }

    @Test
    public void aVlanLeasedToARunThatIsAlreadyDoneIsFreedButAQuarantinedOneIsNot() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        net.lease(f.run(1));
        net.quarantine(net.lease(f.run(2)), "teardown incomplete");
        net.lease(f.run(3));
        f.vlans.doneRuns.add(1L);
        f.vlans.doneRuns.add(2L);
        assertEquals("1100 was stale (run 1 is DONE), so the next run gets it; 1101 stays quarantined", 1100, net.lease(f.run(4)).vlan);
        assertEquals("quarantined", f.vlans.findVlan(1101).state);
        assertTrue(f.vlans.holdsLease(3, 1102));
    }

    @Test
    public void quarantineOfALostLeaseStillKeepsThatVlanOutOfThePool() {
        Fixture f = new Fixture();
        LabNetworkImpl net = f.network();
        net.quarantine(new VlanLease(1101, 9), "release failed");
        assertEquals("quarantined", f.vlans.findVlan(1101).state);
        assertEquals(1100, net.lease(f.run(1)).vlan);
        assertEquals(1102, net.lease(f.run(2)).vlan);
    }

    @Test
    public void attachPutsEveryNicOnTheLabBridgeAndTagWhileThePowerIsOff() {
        Fixture f = new Fixture();
        f.labVm(990001, "virtio=BC:24:11:AA:00:01,bridge=vmbr0,tag=100,link_down=1", "e1000=BC:24:11:AA:00:02,bridge=vmbr0,trunks=10;20");
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        net.attach(ref("pve3", 990001), l);
        assertEquals("virtio=BC:24:11:AA:00:01,bridge=vmbr9,tag=1100,link_down=0", f.pve.vms.get(990001).config.get("net0"));
        assertEquals("e1000=BC:24:11:AA:00:02,bridge=vmbr9,tag=1100,link_down=0", f.pve.vms.get(990001).config.get("net1"));
        assertEquals("one config write for all NICs", 1, f.pve.callsTo("PUT", "/config").size());
        net.verifyIsolated(ref("pve3", 990001), l);
    }

    @Test
    public void attachRefusesARunningVmBecauseALiveRetagWouldHotplugAnUnverifiedNic() {
        Fixture f = new Fixture();
        f.labVm(990001, "virtio=BC:24:11:AA:00:01,bridge=vmbr0").status = "running";
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        refused(() -> net.attach(ref("pve3", 990001), l), "powered off");
        assertTrue(f.pve.callsTo("PUT", "/config").isEmpty());
    }

    @Test
    public void thisLaneNeverEditsAVmOutsideTheLabVmidRange() {
        Fixture f = new Fixture();
        f.pve.add("pve3", 105, "production-sql", "stopped").config.put("net0", "virtio=AA:AA:AA:00:00:01,bridge=vmbr0,tag=40");
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        refused(() -> net.attach(ref("pve3", 105), l), "outside the lab VMID range");
        refused(() -> net.verifyIsolated(ref("pve3", 105), l), "outside the lab VMID range");
        assertTrue(f.pve.callsTo("PUT", "").isEmpty());
        assertEquals("virtio=AA:AA:AA:00:00:01,bridge=vmbr0,tag=40", f.pve.vms.get(105).config.get("net0"));
    }

    @Test
    public void verifyRefusesWhenAnyNicLacksTheLabTagEvenIfAttachSucceeded() {
        Fixture f = new Fixture();
        FakePve.Vm vm = f.labVm(990001, "virtio=BC:24:11:AA:00:01,bridge=vmbr0");
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        net.attach(ref("pve3", 990001), l);
        net.verifyIsolated(ref("pve3", 990001), l);
        vm.config.put("net1", "virtio=BC:24:11:AA:00:09,bridge=vmbr0");
        refused(() -> net.verifyIsolated(ref("pve3", 990001), l), "net1");
        vm.config.put("net1", "virtio=BC:24:11:AA:00:09,bridge=vmbr9,tag=1101");
        refused(() -> net.verifyIsolated(ref("pve3", 990001), l), "tag 1101, not 1100");
        vm.config.put("net1", "virtio=BC:24:11:AA:00:09,bridge=vmbr9,tag=1100,trunks=1;2");
        refused(() -> net.verifyIsolated(ref("pve3", 990001), l), "trunk");
    }

    @Test
    public void verifyReadsTheCurrentConfigNotTheStoredOne() {
        Fixture f = new Fixture();
        f.labVm(990001, "virtio=BC:24:11:AA:00:01,bridge=vmbr0");
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        net.attach(ref("pve3", 990001), l);
        net.verifyIsolated(ref("pve3", 990001), l);
        FakePve.Call last = f.pve.callsTo("GET", "/config").get(f.pve.callsTo("GET", "/config").size() - 1);
        assertEquals("1", last.params.get("current"));
    }

    @Test
    public void aRunThatDoesNotHoldTheLeaseCannotAttachOrVerify() {
        Fixture f = new Fixture();
        f.labVm(990001, "virtio=BC:24:11:AA:00:01,bridge=vmbr0");
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        net.release(l);
        refused(() -> net.attach(ref("pve3", 990001), l), "does not hold");
        refused(() -> net.verifyIsolated(ref("pve3", 990001), new VlanLease(1100, 2)), "does not hold");
        assertNotEquals("virtio=BC:24:11:AA:00:01,bridge=vmbr9,tag=1100,link_down=0", f.pve.vms.get(990001).config.get("net0"));
    }

    @Test
    public void aTargetWithoutALabBridgeCannotAttach() {
        Fixture f = new Fixture();
        f.target.config.remove("bridge");
        f.labVm(990001, "virtio=BC:24:11:AA:00:01,bridge=vmbr0");
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        refused(() -> net.attach(ref("pve3", 990001), l), "no lab bridge");
        assertFalse(f.pve.vms.get(990001).config.get("net0").contains("tag="));
    }

    @Test
    public void aVmWithNoNicIsVacuouslyIsolatedAndIsNotWritten() {
        Fixture f = new Fixture();
        f.labVm(990001);
        LabNetworkImpl net = f.network();
        VlanLease l = net.lease(f.run(1));
        net.attach(ref("pve3", 990001), l);
        net.verifyIsolated(ref("pve3", 990001), l);
        assertTrue(f.pve.callsTo("PUT", "").isEmpty());
    }
}
