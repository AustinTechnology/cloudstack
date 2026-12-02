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

import static org.apache.cloudstack.recoverylabs.Harness.vm;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.recoverylabs.Harness;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Core's real run engine, store, resource log and orphan sweeper driving this lane's real pve-ir driver, reaper and scanner, against the scripted
 * Proxmox cluster and VBR. What a lane unit test cannot show: that the write-ahead rows are the ones the reaper can act on, and that the engine's
 * teardown, quarantine and sweeper behave with them.
 */
public class RestoreEngineIntegrationTest {

    private static class Rig {
        final Fixture f = new Fixture();
        final Harness h = new Harness();
        final ProxmoxInstantRecovery ir;
        final RestoreReaper reaper;
        final RestoreOrphanScanner scanner;

        Rig(String[]... vms) {
            h.seed("stop_dependents", vms);
            f.source.id = h.source.id;
            f.sourceMap.clear();
            f.sourceMap.put(f.source.id, f.source);
            h.lab.targetId = f.target.id;
            h.store.saveLab(h.lab);
            ir = f.wire(new ProxmoxInstantRecovery());
            reaper = new RestoreReaper(f.cleanup);
            scanner = new RestoreOrphanScanner(f.catalog, f.sources, f.pves, f.veeams, reaper);
            h.services.withDrivers(Collections.singletonList(ir)).withReapers(Collections.singletonList(reaper)).withScanners(Collections.singletonList(scanner))
                    .withCatalog(f.catalog);
            h.build();
            for (int id = 990000; id < 990010; id++) {
                f.pve.agentUp.add(id);
            }
        }

        long labVms() {
            return f.pve.vms.stream().filter(v -> v.name != null && v.name.startsWith("rl-") && !v.template).count();
        }
    }

    private static RunVm vmRow(Rig r, Run run, String name) {
        for (RunVm v : r.h.store.runVms(run.id)) {
            if (v.name.equals(name)) {
                return v;
            }
        }
        throw new AssertionError("no run vm " + name);
    }

    @Test
    public void aTwoVmRunRestoresIsolatesBootsAndLeavesNothingBehind() {
        Rig r = new Rig(vm("dc", 1, true), vm("app", 2, true));
        Run run = r.h.runToEnd();

        assertEquals(run.message, "Verified", run.result);
        assertEquals("Completed", run.status);
        assertEquals("HEALTHY", vmRow(r, run, "dc").state);
        assertEquals("HEALTHY", vmRow(r, run, "app").state);
        assertEquals("990000", vmRow(r, run, "dc").labVmid);
        assertEquals("p3-hv03", vmRow(r, run, "dc").labNode);
        assertEquals("the rows the driver wrote are the ones the reaper closed", 0, r.h.store.openResources(run.id).size());
        assertEquals("both Instant Recovery sessions were stopped", 2, r.f.veeam.calls.stream().filter(c -> c.startsWith("stopIr ")).count());
        assertEquals("no lab VM is left on the cluster", 0, r.labVms());
        assertTrue("the production VM and the template are untouched", r.f.pve.has(101) && r.f.pve.has(9000));
        assertTrue(r.h.driver.calls.contains("release 1100"));
        assertFalse("the lab never migrates an Instant Recovery VM", r.f.veeam.calls.stream().anyMatch(c -> c.toLowerCase().contains("migrat")));
        List<String> pve = r.f.pve.calls;
        int isolated = -1;
        for (int i = 0; i < pve.size() && isolated < 0; i++) {
            if (pve.get(i).startsWith("PUT /nodes/p3-hv03/qemu/990000/config") && pve.get(i).contains("link_down=1")) {
                isolated = i;
            }
        }
        int started = pve.indexOf("POST /nodes/p3-hv03/qemu/990000/status/start");
        assertTrue(pve.toString(), isolated >= 0 && started > isolated);
        assertTrue("the plug-in's answers are in History", r.f.history.stream().anyMatch(s -> s.contains("plug-in reports state Running")));
        assertTrue(r.f.history.stream().anyMatch(s -> s.contains("teardown: session stopped, VM 990000 gone")));
    }

    @Test
    public void aRefusedRestoreIsReportedAndAllRowsAreClosed() {
        Rig r = new Rig(vm("dc", 1, true));
        r.f.veeam.startFailure = new CloudRuntimeException("Veeam REST API POST /instantRecovery failed with HTTP 400 disk format not supported");
        Run run = r.h.runToEnd();
        assertFalse("Verified".equals(run.result));
        RunVm dc = vmRow(r, run, "dc");
        assertEquals("UNHEALTHY", dc.state);
        assertTrue(dc.error, dc.error.contains("Restore could not start") && dc.error.contains("HTTP 400"));
        assertEquals(0, r.h.store.openResources(run.id).size());
        assertEquals(0, r.labVms());
        assertTrue("a clean teardown releases the lab VLAN", r.h.driver.calls.contains("release 1100"));
    }

    @Test
    public void aTeardownThatCannotBeVerifiedQuarantinesTheVlanAndAnAdminClearsIt() {
        Rig r = new Rig(vm("dc", 1, true));
        r.f.veeam.onStop = null;
        r.f.pve.deleteIgnored = true;
        Run run = r.h.runToEnd();
        assertEquals("Input Required", run.status);
        assertTrue(run.teardownIncomplete);
        assertTrue("the leftover VM keeps its VLAN", r.h.driver.calls.contains("quarantine 1100"));
        assertFalse(r.h.driver.calls.contains("release 1100"));

        List<OrphanRef> orphans = r.h.orphans.list();
        assertTrue(orphans.stream().anyMatch(o -> o.kind.equals("pve_vm") && o.id.startsWith("res:")));
        OrphanRef scanned = null;
        for (OrphanRef o : orphans) {
            if (o.id.startsWith("scan:pve:7:")) {
                scanned = o;
            }
        }
        assertNotNull("the scanner sees the VM too", scanned);
        assertTrue("pool, range, tag and prefix all match", scanned.allMarkers);

        r.f.pve.deleteIgnored = false;
        List<OrphanRef> rows = new ArrayList<>();
        for (OrphanRef o : orphans) {
            if (o.id.startsWith("res:")) {
                rows.add(o);
            }
        }
        for (OrphanRef o : rows) {
            if (!o.kind.equals("vlan_lease")) {
                assertTrue(r.h.orphans.purge(o.id, 1L));
            }
        }
        for (OrphanRef o : rows) {
            if (o.kind.equals("vlan_lease")) {
                r.h.orphans.purge(o.id, 1L);
            }
        }
        assertEquals(0, r.labVms());
        assertEquals(0, r.h.store.openResources(run.id).size());
        assertTrue(r.h.driver.calls.contains("release 1100"));
    }

    @Test
    public void theSweeperDeletesOnlyAnOrphanWithEveryMarkerAndOlderThanTheGrace() {
        Rig r = new Rig(vm("dc", 1, true));
        FakePve.V all = r.f.pve.addVm(990100, "p3-hv03", "rl-1-old");
        all.pool = "recoverylabs";
        all.tags = "recoverylabs";
        all.cfg.put("meta", "creation-qemu=9.0.2,ctime=1764626400");
        FakePve.V partial = r.f.pve.addVm(990101, "p3-hv03", "rl-1-nopool");
        partial.tags = "recoverylabs";
        partial.cfg.put("meta", "creation-qemu=9.0.2,ctime=1764626400");
        FakePve.V fresh = r.f.pve.addVm(990102, "p3-hv03", "rl-1-fresh");
        fresh.pool = "recoverylabs";
        fresh.tags = "recoverylabs";
        fresh.cfg.put("meta", "creation-qemu=9.0.2,ctime=" + r.h.clock.instant().minusSeconds(60).getEpochSecond());

        r.h.settings.sweeperMode = "alert";
        r.h.orphans.sweepOnce();
        assertEquals("alert mode deletes nothing", 3, r.labVms());
        assertTrue(r.h.alertSent("orphan"));

        r.h.settings.sweeperMode = "delete";
        r.h.orphans.sweepOnce();
        assertFalse("every marker and old enough: deleted", r.f.pve.has(990100));
        assertTrue("a missing marker means alert-only for ever", r.f.pve.has(990101));
        assertTrue("inside the grace period", r.f.pve.has(990102));
        assertTrue(r.f.pve.has(101));
    }
}
