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
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

/** testRecoveryLabTarget (DESIGN 3.2): each check against a scripted cluster, with what it cannot prove said out loud. */
public class TargetTesterTest {

    private static TargetTester tester(Fixture f) {
        return new TargetTester(f.pves, f.veeams, f.sources, f.settings);
    }

    private static List<TargetTester.Check> checks(Fixture f) {
        return tester(f).run(f.target).checks;
    }

    private static boolean has(List<TargetTester.Check> l, String level, String text) {
        return l.stream().anyMatch(c -> c.level.equals(level) && c.text.contains(text));
    }

    @Test
    public void aHealthyTargetIsReadyAndSaysWhatItCouldNotProve() {
        Fixture f = new Fixture();
        TargetTester.Result r = tester(f).run(f.target);
        assertTrue(r.text(), r.ready());
        assertEquals(java.util.Arrays.asList("p3-hv03", "p3-hv05"), r.nodes);
        assertTrue(has(r.checks, "OK", "Proxmox API answers, version 9.0.3"));
        assertTrue(has(r.checks, "OK", "privileges it needs on /pool/recoverylabs"));
        assertTrue(has(r.checks, "OK", "nothing but audit privileges at /"));
        assertTrue(has(r.checks, "OK", "hold no foreign VM"));
        assertTrue(has(r.checks, "OK", "Staging storage veeam-restore: 1500 GiB free"));
        assertTrue(has(r.checks, "OK", "Verifier template 9000 (rl-verifier) is on p3-hv03"));
        assertTrue(has(r.checks, "OK", "Bridge vmbr0 is VLAN-aware on 2 node(s)"));
        assertTrue(has(r.checks, "OK", "lists all 2 node(s)"));
        assertTrue(has(r.checks, "OK", "No Proxmox or Veeam backup job scope"));
        long warnings = r.checks.stream().filter(c -> c.level.equals("WARN")).count();
        assertEquals("the keyring symlink of the Ceph restore storage is the one thing the API cannot show: " + r.text(), 1, warnings);
        assertTrue(has(r.checks, "WARN", "keyring symlink"));
        assertTrue(has(r.checks, "WARN", "not proven here"));
    }

    @Test
    public void aMissingPrivilegeIsNamedWithItsPath() {
        Fixture f = new Fixture();
        f.pve.perms.get("/pool/recoverylabs").remove("VM.Console");
        f.pve.perms.get("/storage/veeam-restore").remove("Datastore.AllocateSpace");
        List<TargetTester.Check> c = checks(f);
        assertTrue(has(c, "FAIL", "lacks VM.Console on /pool/recoverylabs"));
        assertTrue(has(c, "FAIL", "lacks Datastore.AllocateSpace on /storage/veeam-restore"));
        assertFalse(tester(f).run(f.target).ready());
    }

    @Test
    public void aTokenWithWritePrivilegesAtTheRootIsNotReady() {
        Fixture f = new Fixture();
        f.pve.perms.get("/").put("VM.Allocate", 1);
        f.pve.perms.get("/").put("Sys.Modify", 1);
        List<TargetTester.Check> c = checks(f);
        assertTrue(c.toString(), has(c, "FAIL", "VM.Allocate"));
        assertTrue(has(c, "FAIL", "at /"));
    }

    @Test
    public void privilegesThatCannotBeReadAreUnprovenNotPassed() {
        Fixture f = new Fixture();
        f.pve.failures.put("GET /access/permissions", "Proxmox API GET /access/permissions failed with HTTP 403");
        List<TargetTester.Check> c = checks(f);
        assertTrue(has(c, "WARN", "not proven"));
        assertFalse(has(c, "OK", "privileges it needs"));
    }

    @Test
    public void aForeignVmInThePoolOrRangeIsNotReadyAndLeftoversWarn() {
        Fixture f = new Fixture();
        f.pve.addVm(990080, "p3-hv03", "customer-db");
        List<TargetTester.Check> c = checks(f);
        assertTrue(c.toString(), has(c, "FAIL", "990080 (customer-db)"));

        Fixture g = new Fixture();
        g.pve.addVm(990081, "p3-hv03", "rl-3-old").pool = "recoverylabs";
        List<TargetTester.Check> d = checks(g);
        assertTrue(tester(g).run(g.target).ready());
        assertTrue(has(d, "WARN", "1 leftover lab VM(s)"));
    }

    @Test
    public void stagingAndRestoreStorageChecks() {
        Fixture f = new Fixture();
        for (FakePve.Stor s : f.pve.storages) {
            if (s.name.equals("veeam-restore")) {
                s.disk = s.maxdisk - 50 * Fixture.GIB;
            }
        }
        assertTrue(has(checks(f), "WARN", "50 GiB free"));

        Fixture g = new Fixture();
        g.target.config.put(TargetConfig.STAGING_STORAGE, "nowhere");
        assertTrue(has(checks(g), "FAIL", "Staging storage nowhere is not available on any node"));

        Fixture h = new Fixture();
        h.pve.storages.stream().filter(s -> s.name.equals("veeam-restore")).forEach(s -> s.type = "rbd");
        assertTrue(has(checks(h), "WARN", "Instant Recovery needs a file storage"));

        Fixture i = new Fixture();
        i.target.config.remove(TargetConfig.RESTORE_STORAGE);
        assertTrue("not needed while pve-ir is the driver", tester(i).run(i.target).ready());
        i.settings.driver = RestoreConfig.DRIVER_NEWVM;
        assertTrue(has(checks(i), "FAIL", "no restore storage"));
    }

    @Test
    public void theVerifierTemplateMustBeATemplateOnTheCluster() {
        Fixture f = new Fixture();
        f.target.config.put(TargetConfig.VERIFIER_TEMPLATE, "9999");
        assertTrue(has(checks(f), "FAIL", "9999 is not on the cluster"));
        f.target.config.put(TargetConfig.VERIFIER_TEMPLATE, "101");
        assertTrue(has(checks(f), "FAIL", "is not a template"));
        f.target.config.remove(TargetConfig.VERIFIER_TEMPLATE);
        assertTrue(has(checks(f), "WARN", "No verifier template is set"));
    }

    @Test
    public void everyNodeNeedsAVlanAwareLabBridge() {
        Fixture f = new Fixture();
        f.pve.bridgeAware.put("p3-hv05", false);
        assertTrue(has(checks(f), "FAIL", "p3-hv05 bridge vmbr0 is not VLAN-aware"));
        Fixture g = new Fixture();
        g.pve.bridgeAware.remove("p3-hv03");
        assertTrue(has(checks(g), "FAIL", "p3-hv03 has no bridge vmbr0"));
    }

    @Test
    public void anOpenVSwitchLabBridgeCountsAsVlanAware() {
        // P3's vmbr2 is an OVSBridge: Proxmox reports no bridge_vlan_aware flag, yet a NIC tag works on it
        Fixture f = new Fixture();
        f.pve.bridgeAware.keySet().forEach(f.pve.ovsBridge::add);
        assertTrue(has(checks(f), "OK", "Bridge vmbr0 is VLAN-aware on 2 node(s)"));
    }

    @Test
    public void theVeeamPluginMustListTheClusterAndNoSourceMeansNotChecked() {
        Fixture f = new Fixture();
        f.veeam.nodes.get("c1").remove(1);
        assertTrue(has(checks(f), "WARN", "does not list node(s) p3-hv05"));
        f.veeam.nodes.get("c1").removeAll();
        assertTrue(has(checks(f), "FAIL", "lists none of this cluster's nodes"));
        Fixture g = new Fixture();
        g.sourceMap.clear();
        assertTrue(has(checks(g), "WARN", "No VBR source is configured"));
        Fixture h = new Fixture();
        h.veeam.clustersFailure = new CloudRuntimeException("HTTP 503");
        assertTrue("a source that does not answer is that source's own readiness", has(checks(h), "WARN", "could not be asked"));
        assertTrue(tester(h).run(h.target).ready());
    }

    @Test
    public void aBackupJobThatCanIncludeTheLabPoolIsWarnedAboutQ10() {
        Fixture f = new Fixture();
        f.pve.backupJobs.add(FakePve.M.createObjectNode().put("id", "backup-all").put("all", 1).put("enabled", 1));
        f.pve.backupJobs.add(FakePve.M.createObjectNode().put("id", "backup-pool").put("pool", "recoverylabs"));
        f.pve.backupJobs.add(FakePve.M.createObjectNode().put("id", "backup-ids").put("vmid", "101,990005"));
        f.pve.backupJobs.add(FakePve.M.createObjectNode().put("id", "backup-off").put("all", 1).put("enabled", 0));
        f.pve.backupJobs.add(FakePve.M.createObjectNode().put("id", "backup-other").put("vmid", "101,102"));
        com.fasterxml.jackson.databind.node.ObjectNode j1 = f.veeam.jobs.addObject().put("name", "Lab pool job");
        j1.putObject("includes").putArray("objects").addObject().put("type", "Pool").put("id", "recoverylabs");
        com.fasterxml.jackson.databind.node.ObjectNode j2 = f.veeam.jobs.addObject().put("name", "Cluster job");
        j2.putObject("settings").putObject("includes").putArray("objects").addObject().put("type", "Cluster").put("id", "c1");
        com.fasterxml.jackson.databind.node.ObjectNode j3 = f.veeam.jobs.addObject().put("name", "Cascade job");
        j3.putObject("includes").putArray("objects").addObject().put("type", "Pool").put("id", "Cascade");
        List<TargetTester.Check> c = checks(f);
        assertTrue(has(c, "WARN", "Proxmox backup job backup-all backs up all guests"));
        assertTrue(has(c, "WARN", "backup-pool backs up pool recoverylabs"));
        assertTrue(has(c, "WARN", "backup-ids names VMID 990005"));
        assertFalse("a disabled job is no risk", has(c, "WARN", "backup-off"));
        assertFalse(has(c, "WARN", "backup-other"));
        assertTrue(has(c, "WARN", "Veeam job Lab pool job of p2-vbr01 includes pool recoverylabs"));
        assertTrue(has(c, "WARN", "Veeam job Cluster job of p2-vbr01 includes a whole cluster"));
        assertFalse(has(c, "WARN", "Cascade job"));
        assertFalse(has(c, "OK", "No Proxmox or Veeam backup job scope"));
        assertTrue("a warning does not make the target not ready", tester(f).run(f.target).ready());
    }

    @Test
    public void unreadableBackupJobsAreUnprovenNotClean() {
        Fixture f = new Fixture();
        f.pve.failures.put("GET /cluster/backup", "Proxmox API GET /cluster/backup failed with HTTP 403");
        List<TargetTester.Check> c = checks(f);
        assertTrue(has(c, "WARN", "Proxmox backup jobs could not be read"));
    }

    @Test
    public void aRefusedTokenIsOneClearFailureAndNothingElseRuns() {
        Fixture f = new Fixture();
        f.pve.failures.put("GET /version", "Proxmox API GET /version failed with HTTP 401");
        TargetTester.Result r = tester(f).run(f.target);
        assertFalse(r.ready());
        assertEquals(1, r.checks.size());
        assertTrue(r.checks.get(0).text.contains("refused the token"));
        assertEquals("no other call was made", 1, f.pve.calls.size());
    }

    @Test
    public void aKvmTargetIsNotReadyUntilPhase1c() {
        Fixture f = new Fixture();
        f.target.kind = TargetKind.KVM;
        TargetTester.Result r = tester(f).run(f.target);
        assertFalse(r.ready());
        assertTrue(r.text().contains("phase 1c"));
        assertTrue("no Proxmox call for a KVM target", f.pve.calls.isEmpty());
    }
}
