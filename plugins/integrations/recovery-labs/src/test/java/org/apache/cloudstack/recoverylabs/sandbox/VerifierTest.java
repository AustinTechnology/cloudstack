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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VerifierRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

/** DESIGN 6.2: the verifier clone, its single NIC, QGA-only control, check execution and removal. Over a scripted PVE stand-in. */
public class VerifierTest {
    /** What the Debian verifier prints for each script it is given: recorded tool output, keyed by what the script runs. */
    private static class Debian implements Function<String[], Object[]> {
        final List<String> scripts = new ArrayList<>();
        int nics = 1;
        int routes = 0;
        String pingOut = "5 packets transmitted, 4 received, 20% packet loss";
        String bigOut;

        @Override
        public Object[] apply(String[] in) {
            assertEquals("the verifier is driven through /bin/sh on stdin only", "/bin/sh", in[0]);
            scripts.add(in[1]);
            String s = in[1];
            if (s.contains("RL_NICS")) {
                return new Object[] {0, "RL_NICS=" + nics + "\nRL_IF=ens18\nRL_ROUTES=" + routes + "\n", ""};
            }
            if (s.contains("ip addr add")) {
                return new Object[] {0, "", ""};
            }
            if (s.contains(" ping ")) {
                return new Object[] {0, pingOut, ""};
            }
            if (s.contains(" nc ")) {
                return new Object[] {1, "", "nc: connect to 10.1.2.15 port 445 (tcp) failed: Connection refused"};
            }
            if (bigOut != null) {
                return new Object[] {0, bigOut, ""};
            }
            return new Object[] {0, "script output", ""};
        }

        long count(String fragment) {
            return scripts.stream().filter(x -> x.contains(fragment)).count();
        }
    }

    private static Fixture fixtureWith(Debian debian) {
        Fixture f = new Fixture();
        f.pve.vms.get(9000).guest = debian;
        return f;
    }

    private static CheckSpec check(String type, String testIp, String... kv) {
        CheckSpec c = new CheckSpec();
        c.type = type;
        c.testIp = testIp;
        c.vmName = "web01";
        for (int i = 0; i < kv.length; i += 2) {
            c.params.put(kv[i], kv[i + 1]);
        }
        return c;
    }

    private static VerifierRef create(Fixture f, long runId) {
        RunRef run = f.run(runId);
        VlanLease lease = f.lease(run);
        return f.verifier().create(run, lease);
    }

    // ---------------------------------------------------------------- create

    @Test
    public void createClonesTheTemplateWithExactlyOneNicOnTheLabVlanAndStartsIt() {
        Debian d = new Debian();
        Fixture f = fixtureWith(d);
        f.pve.vms.get(9000).config.put("net1", "virtio=BC:24:11:00:00:09,bridge=vmbr0");
        VerifierRef ref = create(f, 1);
        FakePve.Vm vm = f.pve.vms.get(990999);
        assertEquals("rl-1-verifier", vm.name);
        assertEquals("running", vm.status);
        assertEquals("virtio=BC:24:11:00:00:01,bridge=vmbr9,tag=1100,firewall=1,link_down=0", vm.config.get("net0"));
        assertNull("the template's second NIC is removed", vm.config.get("net1"));
        assertEquals("1", vm.config.get("cores"));
        assertEquals("1024", vm.config.get("memory"));
        assertEquals("0", vm.config.get("onboot"));
        assertEquals("0", vm.config.get("protection"));
        assertEquals("recoverylabs", vm.config.get("tags"));
        assertEquals("7/pve3/990999/1", ref.id);
        assertEquals("pve3", ref.node);
        FakePve.Call clone = f.pve.callsTo("POST", "/9000/clone").get(0);
        assertEquals("1", clone.params.get("full"));
        assertEquals("recoverylabs", clone.params.get("pool"));
        assertEquals("990999", clone.params.get("newid"));
    }

    @Test
    public void createIsWriteAheadLoggedAndTakesIdsFromTheTopOfTheRange() {
        Fixture f = fixtureWith(new Debian());
        create(f, 1);
        assertEquals("intend verifier_vm 7/pve3/990999", f.log.events.get(0));
        assertEquals("created 7/pve3/990999", f.log.events.get(1));
        assertEquals(2, f.log.events.size());
    }

    @Test
    public void aTakenVmidIsSkippedAndTheRefusedAttemptIsLoggedAsFailed() {
        Fixture f = fixtureWith(new Debian());
        f.pve.refuseClone.add(990999);
        VerifierRef ref = create(f, 1);
        assertEquals("7/pve3/990998/1", ref.id);
        assertTrue(f.log.events.toString(), f.log.events.contains("failed 7/pve3/990999"));
        assertTrue(f.log.events.contains("created 7/pve3/990998"));
    }

    @Test
    public void aVerifierThatNeverAnswersItsGuestAgentIsRemovedAndTheRunFails() {
        Fixture f = fixtureWith(new Debian());
        f.pve.vms.get(9000).agentUp = false;
        try {
            create(f, 1);
            fail("no agent");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("guest agent did not answer within 180 s"));
        }
        assertNull("nothing is left behind", f.pve.vms.get(990999));
        assertEquals("deleted 7/pve3/990999", f.log.events.get(f.log.events.size() - 1));
    }

    @Test
    public void ifTheGuestSeesTwoNicsTheVerifierIsRefusedEvenThoughProxmoxShowsOne() {
        Debian d = new Debian();
        d.nics = 2;
        Fixture f = fixtureWith(d);
        try {
            create(f, 1);
            fail("two NICs");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("sees 2 network interface(s)"));
        }
        assertNull(f.pve.vms.get(990999));
    }

    @Test
    public void aDefaultRouteInTheTemplateIsRefused() {
        Debian d = new Debian();
        d.routes = 1;
        Fixture f = fixtureWith(d);
        try {
            create(f, 1);
            fail("default route");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("default route"));
        }
        assertNull(f.pve.vms.get(990999));
    }

    @Test
    public void ifTheHalfBuiltVerifierCannotBeDeletedItsRowStaysOpenForTheReaper() {
        Fixture f = fixtureWith(new Debian());
        f.pve.vms.get(9000).agentUp = false;
        f.pve.deleteLeavesVm = true;
        try {
            create(f, 1);
            fail("no agent");
        } catch (CloudRuntimeException e) {
            // expected
        }
        assertFalse(f.log.events.toString(), f.log.events.contains("deleted 7/pve3/990999"));
        assertEquals("created", f.log.state.get(1L));
    }

    @Test
    public void noVerifierWithoutTheLeaseOrATemplate() {
        Fixture f = fixtureWith(new Debian());
        RunRef run = f.run(1);
        try {
            f.verifier().create(run, new VlanLease(1100, 1));
            fail("no lease");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("does not hold lab VLAN"));
        }
        VlanLease lease = f.lease(run);
        f.pve.vms.get(9000).template = false;
        try {
            f.verifier().create(run, lease);
            fail("not a template");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("not a template"));
        }
        f.pve.vms.remove(9000);
        try {
            f.verifier().create(run, lease);
            fail("no template");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("does not exist"));
        }
        assertTrue("nothing was cloned", f.pve.callsTo("POST", "/clone").isEmpty());
    }

    @Test
    public void theLabCanOverrideTheTemplateSizeAndStorage() {
        Fixture f = fixtureWith(new Debian());
        f.pve.template("pve3", 9100, "virtio=BC:24:11:00:00:07,bridge=vmbr0").guest = f.pve.vms.get(9000).guest;
        f.lab.verifier = "{\"cpu\":2,\"ram\":2048,\"template\":9100,\"storage\":\"ceph-ssd\"}";
        create(f, 1);
        FakePve.Vm vm = f.pve.vms.get(990999);
        assertEquals("2", vm.config.get("cores"));
        assertEquals("2048", vm.config.get("memory"));
        assertEquals("ceph-ssd", f.pve.callsTo("POST", "/9100/clone").get(0).params.get("storage"));
    }

    // ---------------------------------------------------------------- run

    @Test
    public void aPingCheckRunsOnTheVerifierAfterItTakesAnAddressOnTheVmSubnet() {
        Debian d = new Debian();
        Fixture f = fixtureWith(d);
        VerifierRef ref = create(f, 1);
        CheckResult r = f.verifier().run(ref, check("ping", "10.1.2.15/24"));
        assertTrue(r.detail, r.passed);
        assertEquals("10.1.2.254/24", ref.address);
        assertEquals(1, d.count("ip addr add '10.1.2.254/24'"));
        assertTrue(r.output.contains("4 received"));
    }

    @Test
    public void theVerifierTakesOneAddressPerSubnetNotOnePerCheck() {
        Debian d = new Debian();
        Fixture f = fixtureWith(d);
        VerifierRef ref = create(f, 1);
        f.verifier().run(ref, check("ping", "10.1.2.15"));
        f.verifier().run(ref, check("ping", "10.1.2.16"));
        f.verifier().run(ref, check("ping", "10.1.3.15"));
        assertEquals(2, d.count("ip addr add"));
        assertEquals("10.1.2.254/24,10.1.3.254/24", ref.address);
    }

    @Test
    public void aFailedCheckIsAResultNeverAnException() {
        Fixture f = fixtureWith(new Debian());
        VerifierRef ref = create(f, 1);
        CheckResult tcp = f.verifier().run(ref, check("tcp", "10.1.2.15", "port", "445"));
        assertFalse(tcp.passed);
        assertTrue(tcp.detail, tcp.detail.contains("cannot connect to 10.1.2.15:445"));
        CheckResult bad = f.verifier().run(ref, check("ping", "1.2.3.4; reboot"));
        assertFalse(bad.passed);
        assertTrue(bad.detail, bad.detail.contains("not valid"));
        CheckResult unknown = f.verifier().run(ref, check("smb", "10.1.2.15"));
        assertFalse(unknown.passed);
    }

    @Test
    public void heartbeatIsSkippedBecauseTheDriverAnswersIt() {
        Fixture f = fixtureWith(new Debian());
        VerifierRef ref = create(f, 1);
        CheckResult r = f.verifier().run(ref, check("heartbeat", "10.1.2.15"));
        assertTrue(r.skipped);
        assertTrue(f.pve.callsTo("POST", "agent/exec").stream().noneMatch(c -> c.params.get("input-data").contains("heartbeat")));
    }

    @Test
    public void aGuestAgentThatStopsAnsweringMakesTheCheckFailNotThrow() {
        Fixture f = fixtureWith(new Debian());
        VerifierRef ref = create(f, 1);
        f.pve.vms.get(990999).agentUp = false;
        CheckResult r = f.verifier().run(ref, check("ping", "10.1.2.15"));
        assertFalse(r.passed);
        assertTrue(r.detail, r.detail.contains("could not run the check"));
    }

    @Test
    public void outputIsCappedAt64Kib() {
        Debian d = new Debian();
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 100_000; i++) {
            big.append('y');
        }
        d.bigOut = big.toString();
        Fixture f = fixtureWith(d);
        VerifierRef ref = create(f, 1);
        f.pve.vms.get(990999).guest = d;
        SandboxStore.ScriptRow s = script("dump", 1, "cat /var/log/huge");
        f.vlans.insertScript(s);
        CheckResult r = f.verifier().run(ref, check("script", "10.1.2.15", "script", "dump"));
        assertTrue(r.detail, r.passed);
        assertTrue(String.valueOf(r.output.length()), r.output.length() <= CheckScripts.OUTPUT_CAP + 64);
        assertTrue(r.output.endsWith("[output truncated at 64 KiB]"));
    }

    private static SandboxStore.ScriptRow script(String name, int version, String body) {
        SandboxStore.ScriptRow s = new SandboxStore.ScriptRow();
        s.name = name;
        s.version = version;
        s.body = body;
        s.timeoutSec = 120;
        s.interpreter = "sh";
        return s;
    }

    @Test
    public void aScriptCheckUsesTheLatestVersionOrTheOneItPinsAndSaysWhich() {
        Debian d = new Debian();
        Fixture f = fixtureWith(d);
        VerifierRef ref = create(f, 1);
        f.vlans.insertScript(script("smb", 1, "echo v1"));
        f.vlans.insertScript(script("smb", 2, "echo v2"));
        CheckResult latest = f.verifier().run(ref, check("script", "10.1.2.15", "script", "smb"));
        assertTrue(latest.detail, latest.passed && latest.detail.contains("script smb v2"));
        CheckResult pinned = f.verifier().run(ref, check("script", "10.1.2.15", "script", "smb", "version", "1"));
        assertTrue(pinned.detail, pinned.detail.contains("script smb v1"));
        assertEquals(1, d.count("echo v1"));
        CheckResult gone = f.verifier().run(ref, check("script", "10.1.2.15", "script", "nothing"));
        assertFalse(gone.passed);
        assertTrue(gone.detail, gone.detail.contains("does not exist or was deleted"));
    }

    @Test
    public void aScriptWithWhereGuestRunsInTheRestoredVmNotOnTheVerifier() {
        Debian d = new Debian();
        Fixture f = fixtureWith(d);
        VerifierRef ref = create(f, 1);
        FakePve.Vm lab = f.labVm(990001, "virtio=AA:BB:CC:00:00:01,bridge=vmbr9,tag=1100");
        lab.status = "running";
        List<String[]> seen = new ArrayList<>();
        lab.guest = in -> {
            seen.add(in);
            return new Object[] {0, "guest says hi", ""};
        };
        RunVm rv = new RunVm();
        rv.name = "web01";
        rv.labVmid = "990001";
        rv.labNode = "pve3";
        f.runVms.add(rv);
        f.vlans.insertScript(script("inguest", 1, "uname -a"));
        CheckSpec c = check("script", "10.1.2.15", "script", "inguest");
        c.where = "guest";
        CheckResult r = f.verifier().run(ref, c);
        assertTrue(r.detail, r.passed);
        assertEquals(1, seen.size());
        assertEquals(0, d.count("uname -a"));
        assertEquals("guest says hi", r.output);
        CheckSpec notScript = check("ping", "10.1.2.15");
        notScript.where = "guest";
        assertFalse(f.verifier().run(ref, notScript).passed);
    }

    @Test
    public void aGuestCheckOnAVmWithoutAnAnsweringAgentFailsInsteadOfPassing() {
        Fixture f = fixtureWith(new Debian());
        VerifierRef ref = create(f, 1);
        FakePve.Vm lab = f.labVm(990001, "virtio=AA:BB:CC:00:00:01,bridge=vmbr9,tag=1100");
        lab.status = "running";
        lab.agentUp = false;
        RunVm rv = new RunVm();
        rv.name = "web01";
        rv.labVmid = "990001";
        rv.labNode = "pve3";
        f.runVms.add(rv);
        f.vlans.insertScript(script("inguest", 1, "uname -a"));
        CheckSpec c = check("script", "10.1.2.15", "script", "inguest");
        c.where = "guest";
        CheckResult r = f.verifier().run(ref, c);
        assertFalse(r.passed);
        assertTrue(r.detail, r.detail.contains("did not answer"));
    }

    // ---------------------------------------------------------------- destroy and reaper

    @Test
    public void destroyStopsAndDeletesTheVerifierAndAgainIsHarmless() {
        Fixture f = fixtureWith(new Debian());
        VerifierRef ref = create(f, 1);
        f.verifier().destroy(ref);
        assertNull(f.pve.vms.get(990999));
        f.verifier().destroy(ref);
        assertFalse(f.pve.callsTo("POST", "status/stop").isEmpty());
        assertEquals("1", f.pve.callsTo("DELETE", "/990999").get(0).params.get("destroy-unreferenced-disks"));
        assertFalse("purge and skiplock need rights the lab token lacks", f.pve.callsTo("DELETE", "/990999").get(0).params.containsKey("purge")
                || f.pve.callsTo("POST", "status/stop").get(0).params.containsKey("skiplock"));
    }

    @Test
    public void destroyThrowsWhenTheDeleteCannotBeReadBack() {
        Fixture f = fixtureWith(new Debian());
        VerifierRef ref = create(f, 1);
        f.pve.deleteLeavesVm = true;
        try {
            f.verifier().destroy(ref);
            fail("still listed");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("still listed"));
        }
    }

    private static ResourceRow row(long runId, String extRef) {
        ResourceRow r = new ResourceRow();
        r.runId = runId;
        r.kind = ResourceKind.VERIFIER_VM.db();
        r.extRef = extRef;
        return r;
    }

    @Test
    public void theReaperHandlesVerifierVmAndNothingElse() {
        VerifierReaper reaper = new Fixture().reaper();
        for (ResourceKind k : ResourceKind.values()) {
            assertEquals(k.name(), k == ResourceKind.VERIFIER_VM, reaper.handles(k));
        }
    }

    @Test
    public void theReaperDeletesTheVerifierAndTreatsAlreadyGoneAsSuccess() {
        Fixture f = fixtureWith(new Debian());
        create(f, 1);
        VerifierReaper reaper = f.reaper();
        assertTrue(reaper.delete(row(1, "7/pve3/990999")));
        assertNull(f.pve.vms.get(990999));
        assertTrue("already gone", reaper.delete(row(1, "7/pve3/990999")));
    }

    @Test
    public void theReaperReportsFalseWhenTheDeleteCannotBeReadBack() {
        Fixture f = fixtureWith(new Debian());
        create(f, 1);
        f.pve.deleteLeavesVm = true;
        assertFalse(f.reaper().delete(row(1, "7/pve3/990999")));
    }

    @Test
    public void theReaperNeverDeletesAVmItDidNotCreate() {
        Fixture f = fixtureWith(new Debian());
        f.pve.add("pve3", 990500, "rl-2-web01", "stopped");
        f.pve.add("pve3", 105, "rl-1-verifier", "stopped");
        for (String ref : new String[] {"7/pve3/990500", "7/pve3/105"}) {
            try {
                f.reaper().delete(row(1, ref));
                fail("deleted " + ref);
            } catch (CloudRuntimeException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("Refusing"));
            }
        }
        assertNotNull(f.pve.vms.get(990500));
        assertNotNull(f.pve.vms.get(105));
        assertTrue(f.pve.callsTo("DELETE", "").isEmpty());
    }
}
