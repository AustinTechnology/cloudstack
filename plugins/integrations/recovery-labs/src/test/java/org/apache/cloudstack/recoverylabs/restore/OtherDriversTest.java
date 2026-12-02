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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreStatus;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

/** pve-newvm (the fallback), lab-clone (test only) and the two 1c KVM drivers that must stay out of reach. */
public class OtherDriversTest {

    // ---------------------------------------------------------------- pve-newvm

    @Test
    public void newVmSendsTheLabTriedRestoreShapeAsANewVmPoweredOffWithNicsDisconnected() {
        Fixture f = new Fixture();
        f.settings.driver = RestoreConfig.DRIVER_NEWVM;
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        assertEquals("rs-sess-1", h.sessionId);
        assertEquals("pve-newvm", h.driverKey);
        com.fasterxml.jackson.databind.JsonNode b = f.veeam.lastRestoreBody;
        assertFalse(b.path("restoreToOriginal").asBoolean(true));
        assertFalse(b.path("powerOnVmAfterRestore").asBoolean(true));
        assertTrue(b.path("disconnectNetworksAfterRestore").asBoolean(false));
        assertEquals("p0.hdd", b.path("storageContainerId").asText());
        assertEquals("rl-42-dg-claude01", b.path("targetVmName").asText());
        assertEquals("AA:BB:CC:DD:EE:FF", b.path("networkAdapters").get(0).path("originalMacAddress").asText());
        assertEquals("the lab bridge, not the production network", "vmbr0", b.path("networkAdapters").get(0).path("value").asText());
        assertEquals("rss:3:rs-sess-1 is the row the reaper uses", "created", f.log.state("rss:3:rs-sess-1"));
        assertEquals("deleted", f.log.state("rs:3:rl-42-dg-claude01"));
        assertTrue(f.log.state("pve:7:990000") != null);
    }

    @Test
    public void newVmNeedsTheRoomForAFullRestore() {
        Fixture f = new Fixture();
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        for (FakePve.Stor s : f.pve.storages) {
            if (s.name.equals("p0.hdd")) {
                s.disk = s.maxdisk - 10 * Fixture.GIB;
            }
        }
        try {
            d.start(f.request("bo-1", "rp-3", "rl-42-a"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("A full restore needs"));
        }
        assertTrue(f.log.events.isEmpty());
    }

    @Test
    public void newVmPollFollowsTheSessionAndMarksTheVm() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        assertEquals(RestoreStatus.State.RUNNING, d.poll(h).state);

        f.veeam.restore = FakeVeeam.session("Finished", "Success");
        assertEquals("finished but no VM yet", RestoreStatus.State.FAILED, d.poll(h).state);

        FakePve.V v = f.pve.addVm(Integer.parseInt(h.state.get("vmid")), "p3-hv05", "rl-42-dg-claude01");
        v.cfg.put("net0", "virtio=AA:BB:CC:DD:EE:FF,bridge=vmbr0");
        RestoreStatus st = d.poll(h);
        assertEquals(st.message, RestoreStatus.State.COMPLETED, st.state);
        assertEquals("recoverylabs", v.pool);
        assertTrue(v.cfg.get("net0").endsWith("link_down=1"));
    }

    @Test
    public void newVmReportsAFailedSessionAndTheHypervisorMessage() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-a"));
        f.veeam.restore = FakeVeeam.session("Finished", "Failed");
        f.veeam.restore.message = "handle_auth_bad_method";
        RestoreStatus st = d.poll(h);
        assertEquals(RestoreStatus.State.FAILED, st.state);
        assertTrue(st.message.contains("handle_auth_bad_method"));
    }

    @Test
    public void newVmTracksTheVmidThePluginChoseInsteadOfTheOneAskedFor() {
        Fixture f = new Fixture();
        f.veeam.onStart = null;
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        f.veeam.restore = FakeVeeam.session("Finished", "Success");
        f.pve.addVm(990500, "p3-hv03", "rl-42-dg-claude01");
        RestoreStatus st = d.poll(h);
        assertEquals(st.message, RestoreStatus.State.COMPLETED, st.state);
        assertEquals("990500", h.state.get("vmid"));
        assertEquals("the new id has its own write-ahead row", "created", f.log.state("pve:7:990500"));
    }

    @Test
    public void newVmTeardownStopsARunningSessionAndDeletesTheVm() {
        Fixture f = new Fixture();
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        RestoreHandle h = d.start(f.request("bo-1", "rp-3", "rl-42-dg-claude01"));
        int vmid = Integer.parseInt(h.state.get("vmid"));
        d.teardown(h);
        assertTrue(f.veeam.calls.contains("stopSession rs-sess-1"));
        assertFalse(f.pve.has(vmid));
    }

    @Test
    public void newVmSupportsOnlyWhenSelected() {
        Fixture f = new Fixture();
        ProxmoxRestoreNewVm d = f.wire(new ProxmoxRestoreNewVm());
        assertFalse("pve-ir is the default", d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        f.settings.driver = RestoreConfig.DRIVER_NEWVM;
        assertTrue(d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        f.target.config.remove(TargetConfig.RESTORE_STORAGE);
        assertFalse(d.ready(f.source, f.target).ready);
    }

    // ---------------------------------------------------------------- lab-clone

    @Test
    public void labCloneIsOffUnlessTheTestSettingIsOn() {
        Fixture f = new Fixture();
        LabClone d = f.wire(new LabClone());
        assertFalse(d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        f.settings.labClone = true;
        assertTrue(d.supports(SourceKind.VBR, TargetKind.PROXMOX, BackupPlatform.PROXMOX));
        assertFalse(d.supports(SourceKind.VBR, TargetKind.KVM, BackupPlatform.PROXMOX));
        assertTrue("ordered before the real drivers", d.getOrder() < new ProxmoxInstantRecovery().getOrder());
    }

    @Test
    public void labCloneClonesATemplateAndTearsItDown() {
        Fixture f = new Fixture();
        f.settings.labClone = true;
        LabClone d = f.wire(new LabClone());
        RestorePointRef rp = d.resolve(f.source, f.vmSpec("vmid:9000"), "latest");
        assertEquals("clone:9000", rp.id);
        assertNull("not a template reference", d.resolve(f.source, f.vmSpec("bo-1"), "latest"));

        f.pve.vm(9000).cfg.put("net0", "virtio=AA:BB:CC:DD:EE:01,bridge=vmbr0");
        RestoreRequest rq = f.request("9000", "clone:9000", "rl-42-web");
        RestoreHandle h = d.start(rq);
        assertEquals("lab-clone", h.driverKey);
        assertEquals("intend pve_vm pve:7:990000", f.log.events.get(0));
        RestoreStatus st = d.poll(h);
        assertEquals(st.message, RestoreStatus.State.COMPLETED, st.state);
        FakePve.V v = f.pve.vm(990000);
        assertEquals("rl-42-web", v.name);
        assertEquals("recoverylabs", v.pool);
        assertEquals("recoverylabs", v.tags);
        assertTrue(v.cfg.get("net0").endsWith("link_down=1"));
        assertEquals("a template is cloned, never started", "stopped", v.status);

        d.teardown(h);
        assertFalse(f.pve.has(990000));
        assertTrue("the template itself is untouched", f.pve.has(9000));
    }

    @Test
    public void aCancelDuringTheCloneWaitsForItAndThenDeletes() {
        Fixture f = new Fixture();
        f.settings.labClone = true;
        LabClone d = f.wire(new LabClone());
        f.pve.taskPolls = 3;
        RestoreHandle h = d.start(f.request("9000", "clone:9000", "rl-42-web"));
        assertEquals("still cloning: Proxmox shows the placeholder name", "VM 990000", f.pve.vm(990000).name);
        d.teardown(h);
        assertFalse("deleted once the clone finished", f.pve.has(990000));
    }

    @Test
    public void labCloneRefusesAnythingThatIsNotATemplate() {
        Fixture f = new Fixture();
        f.settings.labClone = true;
        LabClone d = f.wire(new LabClone());
        try {
            d.start(f.request("101", "clone:101", "rl-42-web"));
            fail("VM 101 is a running production VM, not a template");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("not a template"));
        }
        assertTrue(f.log.events.isEmpty());
        assertEquals("nothing was cloned", 0, f.pve.count("POST /nodes/p3-hv05/qemu/101/clone"));
    }

    // ---------------------------------------------------------------- 1c drivers

    @Test
    public void theKvmDriversAreRegisteredButNeverSelectedAndNeverCreateAnything() {
        for (RestoreDriver d : new RestoreDriver[] {new KvmPublishCopy(), new KvmViaControlService()}) {
            for (SourceKind s : SourceKind.values()) {
                for (TargetKind t : TargetKind.values()) {
                    for (BackupPlatform p : BackupPlatform.values()) {
                        assertFalse(d.key(), d.supports(s, t, p));
                    }
                }
            }
            assertFalse(d.ready(null, null).ready);
            assertTrue(d.ready(null, null).reasons.get(0).contains("phase 1c"));
            try {
                d.start(null);
                fail();
            } catch (UnsupportedOperationException e) {
                assertTrue(e.getMessage().contains("phase 1c"));
            }
            d.teardown(null);
        }
        assertEquals("kvm-publish", new KvmPublishCopy().key());
        assertEquals("kvm-ovirt", new KvmViaControlService().key());
    }

    @Test
    public void ccRecoveryResolvesATenantObjectOnlyWhenTheFlagIsOn() {
        Fixture f = new Fixture();
        f.source.kind = SourceKind.CC_RECOVERY;
        f.veeam.repositories.add("repo-1");
        f.veeam.backupObjects.add(FakeVeeam.M.createObjectNode().put("id", "bo-9").put("name", "web01").put("backupId", "b-9"));
        f.veeam.backupObjects.add(FakeVeeam.M.createObjectNode().put("id", "bo-8").put("name", "web01").put("backupId", "b-8"));
        f.veeam.backupNames.put("b-9", "Acme Corp - Daily\\web01 Backup");
        f.veeam.backupNames.put("b-8", "Other Tenant - Daily\\web01 Backup");
        ProxmoxInstantRecovery d = f.wire(new ProxmoxInstantRecovery());
        try {
            d.resolve(f.source, f.vmSpec("cc:Acme/Daily/web01"), "latest");
            fail("phase 1b is switched off");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("phase 1b"));
        }
        assertFalse("nothing was rescanned while the flag is off", f.veeam.calls.stream().anyMatch(c -> c.startsWith("rescan")));
        f.settings.cc = true;
        RestorePointRef rp = d.resolve(f.source, f.vmSpec("cc:Acme/Daily/web01"), "latest");
        assertEquals("bo-9", rp.backupObjectId);
        assertTrue(f.veeam.calls.contains("rescan [repo-1]"));
        assertEquals("rp-3", rp.id);
        try {
            d.resolve(f.source, f.vmSpec("cc:Nobody/Daily/web01"), "latest");
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("holds no backup object"));
        }
    }
}
