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
package org.apache.cloudstack.recoverylabs.restore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Readiness;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreStatus;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/** pve-ir against the scripted cluster and VBR: the request it sends, the write-ahead rows, the markers, isolation, timeouts and teardown. */
public class ProxmoxInstantRecoveryTest {

    private static ProxmoxInstantRecovery driver(Fixture f) {
        return f.wire(new ProxmoxInstantRecovery());
    }

    @Test
    public void sendsTheInstantRecoveryRequestTheDesignSpecifies() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        RestoreRequest rq = f.request("bo-1", "rp-3", "rl-42-dg-claude01");
        RestoreHandle h = d.start(rq);

        JsonNode b = f.veeam.lastIrBody;
        assertFalse("never restores over the original", b.path("restoreToOriginal").asBoolean(true));
        assertFalse("never deletes an existing VM", b.path("forceDeleteExistingVm").asBoolean(true));
        assertFalse(b.path("powerOnVmAfterRestore").asBoolean(true));
        assertTrue(b.path("disconnectNetworksAfterRestore").asBoolean(false));
        assertEquals("rl-42-dg-claude01", b.path("targetVmName").asText());
        int vmid = Integer.parseInt(b.path("targetVmId").asText());
        assertTrue("the VMID is from the lab range", vmid >= 990000 && vmid <= 990999);
        assertEquals("11111111-2222-3333-4444-555555555555:101", b.path("sourceVmId").asText());
        assertEquals("rp-3", b.path("restorePointId").asText());
        assertEquals("the node with the most free RAM", "n-03", b.path("targetVmClusterId").asText());
        assertEquals("one disk, the cdrom is left out", 1, b.path("diskSettings").size());
        assertEquals("disks go to the staging storage", "veeam-restore", b.path("diskSettings").get(0).path("storageContainerId").asText());
        assertEquals("the adapters go to the lab bridge, never a production network", "vmbr0", b.path("networkAdapters").get(0).path("value").asText());
        assertEquals("AA:BB:CC:DD:EE:FF", b.path("networkAdapters").get(0).path("originalMacAddress").asText());
        assertTrue(b.path("reason").asText().contains("Austin Cloud"));
        assertEquals("ir-sess-1", h.sessionId);
        assertEquals("pve-ir", h.driverKey);
        assertEquals(String.valueOf(vmid), h.state.get("vmid"));
    }

    @Test
    public void writesTheRowsBeforeTheCallAndClosesTheNameRowOnceTheSessionIdIsKnown() {
        Fixture f = new Fixture();
        RestoreHandle h = driver(f).start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        String vmid = h.state.get("vmid");
        assertEquals("intend pve_vm pve:7:" + vmid, f.log.events.get(0));
        assertEquals("intend veeam_ir_session ir:3:rl-42-dg-claude01", f.log.events.get(1));
        assertEquals("created", f.log.state("pve:7:" + vmid));
        assertEquals("the id based row is the one the reaper uses", "created", f.log.state("irs:3:ir-sess-1"));
        assertEquals("the name row is superseded", "deleted", f.log.state("ir:3:rl-42-dg-claude01"));
        int startAt = f.veeam.calls.indexOf("startIr");
        assertTrue(startAt > 0);
    }

    @Test
    public void aRefusedRequestClosesTheIntentsAndFreesTheVmid() {
        Fixture f = new Fixture();
        f.veeam.startFailure = new CloudRuntimeException("Veeam REST API POST /instantRecovery failed with HTTP 400 bad disk");
        ProxmoxInstantRecovery d = driver(f);
        try {
            d.start(f.request("bo-1", "rp-3", "rl-42-a"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("HTTP 400"));
        }
        assertEquals("deleted", f.log.state("pve:7:990000"));
        assertEquals("deleted", f.log.state("ir:3:rl-42-a"));
        RestoreHandle again = null;
        f.veeam.startFailure = null;
        again = d.start(f.request("bo-1", "rp-3", "rl-42-b"));
        assertEquals("the id is reusable after a refusal", "990000", again.state.get("vmid"));
    }

    @Test
    public void aTimeoutLeavesTheRowsForTheReaper() {
        Fixture f = new Fixture();
        f.veeam.startFailure = new CloudRuntimeException("Veeam REST API POST /instantRecovery failed: Read timed out");
        try {
            driver(f).start(f.request("bo-1", "rp-3", "rl-42-a"));
            fail();
        } catch (CloudRuntimeException e) {
            // expected
        }
        assertEquals("a timeout does not prove nothing was created", "intended", f.log.state("pve:7:990000"));
        assertEquals("intended", f.log.state("ir:3:rl-42-a"));
    }

    @Test
    public void twoStartsNeverChooseTheSameVmid() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxInstantRecovery d = driver(f);
        String a = d.start(f.request("bo-1", "rp-3", "rl-42-a")).state.get("vmid");
        String b = d.start(f.request("bo-1", "rp-3", "rl-42-b")).state.get("vmid");
        assertEquals("990000", a);
        assertEquals("990001", b);
    }

    @Test
    public void pollMarksIsolatesAndCompletesOnceTheVmAppears() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        assertEquals("not on the cluster yet", RestoreStatus.State.RUNNING, d.poll(h).state);

        f.veeam.onStart = null;
        FakePve.V v = f.pve.addVm(Integer.parseInt(h.state.get("vmid")), "p3-hv03", "rl-42-dg-claude01");
        v.cfg.put("scsi0", "veeam-restore:" + v.vmid + "/vm-" + v.vmid + "-disk-0.qcow2,size=100G");
        v.cfg.put("net0", "virtio=AA:BB:CC:DD:EE:FF,bridge=vmbr0,firewall=1");
        v.cfg.put("net1", "virtio=AA:BB:CC:DD:EE:00,bridge=vmbr0,link_down=1");
        v.cfg.put("onboot", "1");

        RestoreStatus st = d.poll(h);
        assertEquals(st.message, RestoreStatus.State.COMPLETED, st.state);
        assertEquals("pool marker", "recoverylabs", v.pool);
        assertEquals("tag marker", "recoverylabs", v.tags);
        assertEquals("never starts on boot", "0", v.cfg.get("onboot"));
        assertTrue("the NIC Veeam left connected is disconnected here", v.cfg.get("net0").endsWith(",link_down=1"));
        assertEquals("a NIC that was already down is not touched again", "virtio=AA:BB:CC:DD:EE:00,bridge=vmbr0,link_down=1", v.cfg.get("net1"));
        assertEquals("still powered off", "stopped", v.status);
        assertEquals("1", h.state.get("marked"));
        assertEquals("Running", h.state.get("plugin.state"));

        int puts = f.pve.count("PUT");
        assertEquals(RestoreStatus.State.COMPLETED, d.poll(h).state);
        assertEquals("marking is done once", puts, f.pve.count("PUT"));
        assertTrue("what the plug-in returned is in History", f.history.stream().anyMatch(s -> s.contains("plug-in reports state Running")));
    }

    @Test
    public void aFailedSessionFailsTheRestoreWithTheMessage() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-a"));
        f.veeam.ir = FakeVeeam.session("Finished", "Failed");
        f.veeam.ir.message = "disk mount failed";
        RestoreStatus st = d.poll(h);
        assertEquals(RestoreStatus.State.FAILED, st.state);
        assertTrue(st.message, st.message.contains("disk mount failed"));
    }

    @Test
    public void aSessionThatNeverPublishesTimesOut() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-a"));
        h.state.put("startedMs", String.valueOf(System.currentTimeMillis() - 31 * 60_000L));
        assertEquals(RestoreStatus.State.TIMED_OUT, d.poll(h).state);
    }

    @Test
    public void notEnoughStagingSpaceStopsBeforeAnythingIsCreated() {
        Fixture f = new Fixture();
        f.veeam.irStorage.removeAll();
        f.veeam.irStorage.addObject().put("id", "veeam-restore").put("freeSpace", 10 * Fixture.GIB);
        try {
            driver(f).start(f.request("bo-1", "rp-3", "rl-42-a"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Instant Recovery needs"));
        }
        assertTrue("no row, no Veeam call", f.log.events.isEmpty());
        assertFalse(f.veeam.calls.contains("startIr"));
    }

    @Test
    public void aVmVeeamDoesNotListIsNotRestoredBlindly() {
        Fixture f = new Fixture();
        f.veeam.inventoryId = null;
        try {
            driver(f).start(f.request("bo-1", "rp-3", "rl-42-a"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("inventory does not list"));
        }
        assertTrue(f.log.events.isEmpty());
    }

    @Test
    public void teardownStopsTheSessionNeverMigratesAndIsIdempotent() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        int vmid = Integer.parseInt(h.state.get("vmid"));
        assertTrue(f.pve.has(vmid));
        d.teardown(h);
        assertTrue(f.veeam.calls.contains("stopIr ir-sess-1"));
        assertFalse("the VM is gone", f.pve.has(vmid));
        assertTrue("migration is not a call the lab client even has", f.veeam.calls.stream().noneMatch(c -> c.toLowerCase().contains("migrat")));
        d.teardown(h);
        assertEquals("a second teardown finds nothing to do", 1, f.veeam.calls.stream().filter(c -> c.equals("stopIr ir-sess-1")).count());
        assertEquals("990000 is free again", 990000, f.vmids.allocate(7, new java.util.HashSet<>(), 990000, 990999));
    }

    @Test
    public void teardownDeletesTheVmItselfWhenVeeamLeavesItBehind() {
        Fixture f = new Fixture();
        f.veeam.onStop = null;
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        int vmid = Integer.parseInt(h.state.get("vmid"));
        f.pve.vm(vmid).status = "running";
        d.teardown(h);
        assertFalse(f.pve.has(vmid));
        assertEquals("a running VM is stopped before it is deleted", 1, f.pve.count("POST /nodes/p3-hv03/qemu/" + vmid + "/status/stop"));
    }

    @Test
    public void vmReportsTheNodeVmidDisksAndWhatThePluginSaid() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        FakePve.V v = f.pve.addVm(Integer.parseInt(h.state.get("vmid")), "p3-hv03", "rl-42-dg-claude01");
        v.cfg.put("scsi0", "veeam-restore:" + v.vmid + "/vm-" + v.vmid + "-disk-0.qcow2,size=100G");
        v.cfg.put("ide2", "none,media=cdrom");
        d.poll(h);
        LabVmRef ref = d.vm(h);
        assertEquals("p3-hv03", ref.node);
        assertEquals(h.state.get("vmid"), ref.vmid);
        assertEquals("rl-42-dg-claude01", ref.name);
        assertEquals(1, ref.disks.size());
        assertEquals("Running", ref.attrs.get("plugin.state"));
        assertEquals("pve-ir", ref.attrs.get("driver"));
    }

    @Test
    public void powerOnAndHeartbeat() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        int vmid = Integer.parseInt(h.state.get("vmid"));
        assertFalse("not running: no heartbeat", d.heartbeat(h));
        d.powerOn(h);
        assertEquals("running", f.pve.vm(vmid).status);
        assertFalse("the agent is not up yet", d.heartbeat(h));
        f.pve.agentUp.add(vmid);
        assertTrue(d.heartbeat(h));
    }

    @Test
    public void resolveFollowsThePolicy() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        RestorePointRef latest = d.resolve(f.source, f.vmSpec("bo-1"), "latest");
        assertEquals("rp-3", latest.id);
        assertEquals("bo-1", latest.backupObjectId);
        assertEquals("rp-1", d.resolve(f.source, f.vmSpec("bo-1"), "fixed:rp-1").id);
        assertNull(d.resolve(f.source, f.vmSpec("bo-1"), "fixed:missing"));
        f.veeam.points.clear();
        assertNull("an object with no restore point", d.resolve(f.source, f.vmSpec("bo-1"), "latest"));
    }

    @Test
    public void supportsOnlyTheConfiguredVeeamPathForProxmoxBackupsOnAProxmoxTarget() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        assertTrue(d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        assertFalse("a native KVM target is phase 1c", d.supports(SourceKind.VBR, TargetKind.KVM, BackupPlatform.PROXMOX));
        assertFalse("Hyper-V and VMware backups are open item Q4", d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.HYPERV));
        assertFalse("Cloud Connect recovery is phase 1b, off", d.supports(SourceKind.CC_RECOVERY, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        f.settings.cc = true;
        assertTrue(d.supports(SourceKind.CC_RECOVERY, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        f.settings.driver = RestoreConfig.DRIVER_NEWVM;
        assertFalse("the fallback driver is selected instead", d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
    }

    @Test
    public void readyNamesWhatIsMissing() {
        Fixture f = new Fixture();
        ProxmoxInstantRecovery d = driver(f);
        assertTrue(d.ready(f.source, f.target).ready);

        f.target.config.remove(TargetConfig.STAGING_STORAGE);
        Readiness r = d.ready(f.source, f.target);
        assertFalse(r.ready);
        assertTrue(r.reasons.get(0).contains("no staging storage"));

        f.target.config.put(TargetConfig.STAGING_STORAGE, "nowhere");
        r = d.ready(f.source, f.target);
        assertFalse(r.ready);
        assertTrue(r.reasons.toString(), r.reasons.get(0).contains("not available on any node"));

        f.target.config.put(TargetConfig.STAGING_STORAGE, "veeam-restore");
        f.pve.failures.put("GET /version", "Proxmox API GET /version failed with HTTP 401");
        r = d.ready(f.source, f.target);
        assertFalse(r.ready);
        assertTrue(r.reasons.get(0).contains("does not answer"));

        f.pve.failures.clear();
        f.veeam.clustersFailure = new CloudRuntimeException("HTTP 503");
        r = d.ready(f.source, f.target);
        assertFalse(r.ready);
        assertTrue(r.reasons.get(0).contains("plug-in"));
        assertNotNull(r.reasons);
    }
}
