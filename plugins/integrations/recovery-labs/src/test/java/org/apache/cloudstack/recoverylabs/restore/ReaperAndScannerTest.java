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

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

/** The reaper deletes what a row names and reads it back; the scanner finds what no live run owns and marks what the sweeper may delete. */
public class ReaperAndScannerTest {

    private static ResourceRow row(ResourceKind kind, String ext) {
        ResourceRow r = new ResourceRow();
        r.kind = kind.db();
        r.extRef = ext;
        return r;
    }

    private static RestoreReaper reaper(Fixture f) {
        return new RestoreReaper(f.cleanup);
    }

    // ---------------------------------------------------------------- reaper

    @Test
    public void handlesExactlyTheKindsTheDesignGivesTheRestoreLane() {
        RestoreReaper r = reaper(new Fixture());
        for (ResourceKind k : ResourceKind.values()) {
            boolean ours = Arrays.asList(ResourceKind.VEEAM_IR_SESSION, ResourceKind.VEEAM_RESTORE_SESSION, ResourceKind.VEEAM_PUBLISH, ResourceKind.PVE_VM,
                    ResourceKind.RBD_IMAGE).contains(k);
            assertEquals(k.db(), ours, r.handles(k));
        }
        assertFalse("sandbox owns the verifier VM", r.handles(ResourceKind.VERIFIER_VM));
        assertFalse("evidence owns the clones and mounts", r.handles(ResourceKind.RBD_CLONE) || r.handles(ResourceKind.WORKER_MOUNT));
        assertFalse("core owns the lease", r.handles(ResourceKind.VLAN_LEASE));
    }

    @Test
    public void deletesALabVmAndReadsItBack() {
        Fixture f = new Fixture();
        f.pve.addVm(990010, "p3-hv03", "rl-5-web").status = "running";
        assertTrue(reaper(f).delete(row(ResourceKind.PVE_VM, "pve:7:990010")));
        assertFalse(f.pve.has(990010));
        assertTrue("already gone is success", reaper(f).delete(row(ResourceKind.PVE_VM, "pve:7:990010")));
    }

    @Test
    public void saysNotGoneWhenTheVmIsStillThere() {
        Fixture f = new Fixture();
        f.pve.addVm(990010, "p3-hv03", "rl-5-web");
        f.pve.deleteIgnored = true;
        assertFalse("the delete could not be read back", reaper(f).delete(row(ResourceKind.PVE_VM, "pve:7:990010")));
    }

    @Test
    public void neverDeletesAGuestOutsideTheRangeOrWithoutTheLabName() {
        Fixture f = new Fixture();
        try {
            reaper(f).delete(row(ResourceKind.PVE_VM, "pve:7:101"));
            fail("VM 101 is a production guest");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("outside the lab VMID range"));
        }
        f.pve.addVm(990011, "p3-hv03", "customer-db");
        try {
            reaper(f).delete(row(ResourceKind.PVE_VM, "pve:7:990011"));
            fail("an id collision inside the range must not delete a foreign guest");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("does not start with rl-"));
        }
        assertTrue(f.pve.has(101));
        assertTrue(f.pve.has(990011));
        assertEquals("no delete was even sent", 0, f.pve.count("DELETE"));
    }

    @Test
    public void stopsInstantRecoveryAndRestoreSessionsByIdAndByName() {
        Fixture f = new Fixture();
        assertTrue(reaper(f).delete(row(ResourceKind.VEEAM_IR_SESSION, "irs:3:ir-sess-1")));
        assertTrue(f.veeam.calls.contains("stopIr ir-sess-1"));

        Fixture g = new Fixture();
        g.veeam.irGone = true;
        assertTrue("a session Veeam no longer knows is gone", reaper(g).delete(row(ResourceKind.VEEAM_IR_SESSION, "irs:3:ir-sess-1")));
        assertFalse(g.veeam.calls.contains("stopIr ir-sess-1"));

        Fixture h = new Fixture();
        assertTrue(reaper(h).delete(row(ResourceKind.VEEAM_RESTORE_SESSION, "rss:3:rs-sess-1")));
        assertTrue(h.veeam.calls.contains("stopSession rs-sess-1"));

        Fixture n = new Fixture();
        VeeamApi.PluginSession s = new VeeamApi.PluginSession();
        s.id = "sess-77";
        s.name = "Instant Recovery of rl-42-web";
        s.state = "Working";
        n.veeam.sessions.add(s);
        n.veeam.ir = FakeVeeam.session("Running", null);
        assertTrue(reaper(n).delete(row(ResourceKind.VEEAM_IR_SESSION, "ir:3:rl-42-web")));
        assertTrue("found by the name the row was written with", n.veeam.calls.contains("stopIr sess-77"));

        Fixture none = new Fixture();
        assertTrue("no session by that name: nothing to stop", reaper(none).delete(row(ResourceKind.VEEAM_IR_SESSION, "ir:3:rl-42-web")));
    }

    @Test
    public void unpublishesAndDeletesLabVolumesOnly() {
        Fixture f = new Fixture();
        f.veeam.published.add("mount-1");
        assertTrue(reaper(f).delete(row(ResourceKind.VEEAM_PUBLISH, "pub:3:mount-1")));
        assertTrue(f.veeam.calls.contains("unpublish mount-1"));

        f.pve.volume("p0.hdd", "p0.hdd:rl-42-disk0", null);
        f.pve.volume("p0.hdd", "p0.hdd:vm-990003-disk-0", 990003);
        f.pve.volume("p0.hdd", "p0.hdd:vm-101-disk-0", 101);
        assertTrue(reaper(f).delete(row(ResourceKind.RBD_IMAGE, "rbd:7:p3-hv03:p0.hdd:rl-42-disk0")));
        assertTrue(reaper(f).delete(row(ResourceKind.RBD_IMAGE, "rbd:7:p3-hv03:p0.hdd:vm-990003-disk-0")));
        try {
            reaper(f).delete(row(ResourceKind.RBD_IMAGE, "rbd:7:p3-hv03:p0.hdd:vm-101-disk-0"));
            fail("a production disk is not ours");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("Refusing to delete volume"));
        }
        assertEquals(1, f.pve.volumes.size());
        assertTrue("an image that is not there is gone", reaper(f).delete(row(ResourceKind.RBD_IMAGE, "rbd:7:p3-hv03:p0.hdd:rl-99-nothing")));
    }

    @Test
    public void aReferenceThisLaneDidNotWriteIsRefused() {
        try {
            reaper(new Fixture()).delete(row(ResourceKind.PVE_VM, "somebody-elses"));
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Unknown ext_ref"));
        }
    }

    // ---------------------------------------------------------------- scanner

    private static RestoreOrphanScanner scanner(Fixture f) {
        return new RestoreOrphanScanner(f.catalog, f.sources, f.pves, f.veeams, reaper(f));
    }

    private static OrphanRef byId(List<OrphanRef> l, String id) {
        for (OrphanRef o : l) {
            if (o.id.equals(id)) {
                return o;
            }
        }
        return null;
    }

    @Test
    public void allMarkersIsTrueOnlyWhenPoolRangeTagAndPrefixAllMatch() {
        Fixture f = new Fixture();
        FakePve.V full = f.pve.addVm(990020, "p3-hv03", "rl-9-all");
        full.pool = "recoverylabs";
        full.tags = "recoverylabs";
        full.cfg.put("meta", "creation-qemu=9.0.2,ctime=1764626400");
        f.pve.addVm(990021, "p3-hv03", "rl-9-nopool").tags = "recoverylabs";
        FakePve.V noRange = f.pve.addVm(500, "p3-hv03", "rl-9-lowid");
        noRange.pool = "recoverylabs";
        noRange.tags = "recoverylabs";
        f.pve.addVm(990022, "p3-hv03", "customer-vm");
        FakePve.V tagged = f.pve.addVm(700, "p3-hv05", "web02");
        tagged.tags = "other;recoverylabs";

        List<OrphanRef> out = scanner(f).scan(Collections.emptySet());
        OrphanRef a = byId(out, "pve:7:990020");
        assertNotNull(a);
        assertTrue("pool, range, tag and prefix", a.allMarkers);
        assertEquals("pve_vm", a.kind);
        assertEquals(java.time.Instant.ofEpochSecond(1764626400), a.age);
        assertEquals("P3-Cluster03 labs", a.target);
        assertFalse("no pool", byId(out, "pve:7:990021").allMarkers);
        assertFalse("outside the range", byId(out, "pve:7:500").allMarkers);
        assertFalse("range only", byId(out, "pve:7:990022").allMarkers);
        assertTrue(byId(out, "pve:7:990022").reason.contains("alert-only"));
        assertFalse("tag only", byId(out, "pve:7:700").allMarkers);
        assertNull("production VM 101 matches no marker", byId(out, "pve:7:101"));
        assertNull("the verifier template is never an orphan", byId(out, "pve:7:9000"));
    }

    @Test
    public void aVmALiveRunOwnsIsNotAnOrphan() {
        Fixture f = new Fixture();
        FakePve.V v = f.pve.addVm(990030, "p3-hv03", "rl-9-mine");
        v.pool = "recoverylabs";
        Set<String> owned = new HashSet<>(Arrays.asList("pve:7:990030"));
        assertTrue(scanner(f).scan(owned).isEmpty());
        assertEquals(1, scanner(f).scan(Collections.emptySet()).size());
    }

    @Test
    public void aLiveRunsVerifierIsNotAnOrphan() {
        Fixture f = new Fixture();
        FakePve.V v = f.pve.addVm(990031, "p3-hv03", "rl-9-verifier");
        v.pool = "recoverylabs";
        assertTrue("the sandbox lane's verifier_vm row owns it", scanner(f).scan(new HashSet<>(Arrays.asList("7/p3-hv03/990031"))).isEmpty());
        assertEquals("another target's verifier with the same VMID does not", 1, scanner(f).scan(new HashSet<>(Arrays.asList("8/p3-hv03/990031"))).size());
        assertEquals(1, scanner(f).scan(new HashSet<>(Arrays.asList("7/p3-hv03/9900311"))).size());
    }

    @Test
    public void findsLabSessionsAndImagesAndLeavesThemAlertOnly() {
        Fixture f = new Fixture();
        VeeamApi.PluginSession live = new VeeamApi.PluginSession();
        live.id = "s-1";
        live.name = "Instant Recovery rl-12-web01";
        live.state = "Working";
        live.type = "InstantRecovery";
        VeeamApi.PluginSession done = new VeeamApi.PluginSession();
        done.id = "s-2";
        done.name = "rl-12-old";
        done.state = "Finished";
        VeeamApi.PluginSession backup = new VeeamApi.PluginSession();
        backup.id = "s-3";
        backup.name = "Backup job nightly";
        backup.state = "Working";
        f.veeam.sessions.addAll(Arrays.asList(live, done, backup));
        f.pve.volume("p0.hdd", "p0.hdd:rl-12-disk", null);
        f.pve.volume("p0.hdd", "p0.hdd:vm-990050-disk-0", 990050);
        f.pve.volume("p0.hdd", "p0.hdd:vm-101-disk-0", 101);

        List<OrphanRef> out = scanner(f).scan(Collections.emptySet());
        OrphanRef s = byId(out, "irs:3:s-1");
        assertNotNull(s);
        assertEquals("veeam_ir_session", s.kind);
        assertFalse("only the name is known, so never deleted by the sweeper", s.allMarkers);
        assertNull("a finished session is not an orphan", byId(out, "irs:3:s-2"));
        assertNull("a backup job session is not ours", byId(out, "irs:3:s-3"));
        OrphanRef img = byId(out, "rbd:7:p3-hv03:p0.hdd:rl-12-disk");
        assertNotNull(img);
        assertFalse(img.allMarkers);
        assertNotNull("a lab VMID with no VM", byId(out, "rbd:7:p3-hv03:p0.hdd:vm-990050-disk-0"));
        assertNull("a production disk", byId(out, "rbd:7:p3-hv03:p0.hdd:vm-101-disk-0"));
        assertEquals("a shared volume is listed once, not once per node", 1, out.stream().filter(o -> o.id.contains("rl-12-disk")).count());
    }

    @Test
    public void purgeDeletesThroughTheReaperWithTheSameSafetyRules() {
        Fixture f = new Fixture();
        FakePve.V v = f.pve.addVm(990040, "p3-hv03", "rl-9-x");
        v.pool = "recoverylabs";
        v.tags = "recoverylabs";
        List<OrphanRef> out = scanner(f).scan(Collections.emptySet());
        assertTrue(scanner(f).purge(byId(out, "pve:7:990040")));
        assertFalse(f.pve.has(990040));

        FakePve.V foreign = f.pve.addVm(990041, "p3-hv03", "customer-vm");
        foreign.pool = "recoverylabs";
        OrphanRef o = byId(scanner(f).scan(Collections.emptySet()), "pve:7:990041");
        assertFalse(o.allMarkers);
        try {
            scanner(f).purge(o);
            fail("a VM without the lab name is never deleted, even by an admin");
        } catch (CloudRuntimeException e) {
            assertTrue(f.pve.has(990041));
        }
    }

    @Test
    public void anUnreachableTargetDoesNotHideTheOthers() {
        Fixture f = new Fixture();
        f.pve.addVm(990060, "p3-hv03", "rl-9-y").pool = "recoverylabs";
        f.pve.failures.put("GET /cluster/resources", "HTTP 500");
        assertTrue("the scan reports nothing rather than failing the sweeper", scanner(f).scan(Collections.emptySet()).isEmpty());
        f.pve.failures.clear();
        assertEquals(1, scanner(f).scan(Collections.emptySet()).size());
    }
}
