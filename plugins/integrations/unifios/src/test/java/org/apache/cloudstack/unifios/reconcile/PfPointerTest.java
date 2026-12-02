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
package org.apache.cloudstack.unifios.reconcile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** The STUN rule decision table (DESIGN 4.3) and its single apply pass. */
public class PfPointerTest {
    private static final String CTL = "ctl-uuid-1";

    /** Records every call, so the order revoke, add, apply can be checked. */
    static final class FakeGateway implements PfGateway {
        final List<String> calls = new ArrayList<>();
        final List<PfRuleView> rules = new ArrayList<>();
        long nextId = 100;
        boolean failApply;
        boolean applyActivates = true;

        @Override
        public List<PfRuleView> rulesOn(long ipId) {
            return rules;
        }

        @Override
        public List<NodeVm> nodeVms(long k8s, long network) {
            return Collections.emptyList();
        }

        @Override
        public void revoke(long ruleId) {
            calls.add("revoke " + ruleId);
            for (PfRuleView r : rules) {
                if (r.id == ruleId) {
                    r.state = "Revoke";
                }
            }
        }

        @Override
        public long add(long ipId, int sourcePort, NodeVm target, int nodePort, long networkId, String controllerUuid, String clusterUuid) {
            calls.add("add " + target.ip + ":" + nodePort);
            PfRuleView r = rule(nextId++, "Add", 3480, target.ip, nodePort, target.vmId, controllerUuid);
            rules.add(r);
            return r.id;
        }

        @Override
        public void apply(long ipId) {
            calls.add("apply");
            if (failApply) {
                throw new IllegalStateException("virtual router unreachable");
            }
            if (applyActivates) {
                for (PfRuleView r : rules) {
                    if ("Add".equals(r.state)) {
                        r.state = "Active";
                    }
                }
                rules.removeIf(r -> "Revoke".equals(r.state));
            }
        }

        @Override
        public PfRuleView find(long ruleId) {
            for (PfRuleView r : rules) {
                if (r.id == ruleId) {
                    return r;
                }
            }
            return null;
        }
    }

    static PfRuleView rule(long id, String state, int port, String destIp, int destPort, long vm, String tag) {
        PfRuleView r = new PfRuleView();
        r.id = id;
        r.state = state;
        r.protocol = "udp";
        r.sourceStart = port;
        r.sourceEnd = port;
        r.destIp = destIp;
        r.destPort = destPort;
        r.vmId = vm;
        r.controllerTag = tag;
        return r;
    }

    static PodView runningOn(String node) {
        PodView p = new PodView();
        p.name = "uos-0";
        p.phase = "Running";
        p.ready = true;
        p.nodeName = node;
        return p;
    }

    static PfPointer.Observation observe(PodView pod, NodeVm vm, Integer nodePort, Long recorded, PfRuleView... rules) {
        PfPointer.Observation o = new PfPointer.Observation();
        o.controllerUuid = CTL;
        o.recordedRuleId = recorded;
        o.stunPort = 3480;
        o.nodePort = nodePort;
        o.pod = pod;
        o.nodeVm = vm;
        o.rulesOnIp = Arrays.asList(rules);
        return o;
    }

    private static final NodeVm NODE_A = new NodeVm(10, "worker-a", "172.31.1.10");
    private static final NodeVm NODE_B = new NodeVm(11, "worker-b", "172.31.1.11");

    @Test
    public void ruleAlreadyOnThePodsNodeIsLeftAlone() {
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, 5L, rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL)));
        assertEquals(PfPointer.Action.NONE, p.action);
    }

    @Test
    public void podMovedRepointsTheRule() {
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("worker-b"), NODE_B, 31494, 5L, rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL)));
        assertEquals(PfPointer.Action.REPOINT, p.action);
        assertEquals(5, p.old.id);
        assertEquals(11, p.target.vmId);
    }

    @Test
    public void aChangedNodePortAlsoRepoints() {
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31999, 5L, rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL)));
        assertEquals(PfPointer.Action.REPOINT, p.action);
    }

    @Test
    public void revokeAddAndOneApplyPassInThatOrder() {
        FakeGateway gw = new FakeGateway();
        PfRuleView old = rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL);
        gw.rules.add(old);
        PfPointer.Observation o = observe(runningOn("worker-b"), NODE_B, 31494, 5L, old);
        PfPointer.Plan plan = PfPointer.plan(o);
        PfPointer.Outcome out = PfPointer.execute(plan, o, gw, 9, 8, "cluster-uuid");
        assertTrue(out.ok);
        assertEquals(Arrays.asList("revoke 5", "add 172.31.1.11:31494", "apply"), gw.calls);
        assertEquals(Long.valueOf(100), out.ruleId);
        assertEquals(Long.valueOf(5), out.oldRuleId);
    }

    @Test
    public void nodeWithoutACloudStackVmLeavesTheRuleAndReportsIt() {
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("external-node"), null, 31494, 5L, rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL)));
        assertEquals(PfPointer.Action.NODE_VM_MISSING, p.action);
        assertEquals("STUN: node external-node has no CloudStack VM", p.detail);
        assertEquals(5, p.old.id);
    }

    @Test
    public void applyFailureKeepsTheRowsAndReportsOnlyTheExceptionType() {
        FakeGateway gw = new FakeGateway();
        gw.failApply = true;
        PfRuleView old = rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL);
        gw.rules.add(old);
        PfPointer.Observation o = observe(runningOn("worker-b"), NODE_B, 31494, 5L, old);
        PfPointer.Outcome out = PfPointer.execute(PfPointer.plan(o), o, gw, 9, 8, "cluster-uuid");
        assertFalse(out.ok);
        assertEquals("IllegalStateException", out.error);
        assertEquals(Arrays.asList("revoke 5", "add 172.31.1.11:31494", "apply"), gw.calls);
        // the next cycle sees the old rule revoked and the new one still in Add: it creates nothing new
        PfPointer.Observation next = observe(runningOn("worker-b"), NODE_B, 31494, 5L, gw.rules.toArray(new PfRuleView[0]));
        PfPointer.Plan again = PfPointer.plan(next);
        assertEquals(PfPointer.Action.REAPPLY, again.action);
    }

    @Test
    public void aRuleThatIsNotActiveAfterApplyIsAFailure() {
        FakeGateway gw = new FakeGateway();
        gw.applyActivates = false;
        PfPointer.Observation o = observe(runningOn("worker-a"), NODE_A, 31494, null);
        PfPointer.Outcome out = PfPointer.execute(PfPointer.plan(o), o, gw, 9, 8, "c");
        assertFalse(out.ok);
        assertEquals("new rule not Active after apply", out.error);
    }

    @Test
    public void noRuleYetIsCreatedOnceThePodRuns() {
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, null));
        assertEquals(PfPointer.Action.CREATE, p.action);
        assertNull(p.old);
    }

    @Test
    public void podNotRunningKeepsTheExistingRule() {
        PodView pending = runningOn("worker-b");
        pending.phase = "Pending";
        PodView terminating = runningOn("worker-b");
        terminating.terminating = true;
        for (PodView pod : new PodView[] {pending, terminating, null}) {
            PfPointer.Plan p = PfPointer.plan(observe(pod, NODE_B, 31494, 5L, rule(5, "Active", 3480, "172.31.1.10", 31494, 10, CTL)));
            assertEquals(PfPointer.Action.WAIT, p.action);
            assertEquals(5, p.old.id);
        }
    }

    @Test
    public void unknownNodePortWaits() {
        assertEquals(PfPointer.Action.WAIT, PfPointer.plan(observe(runningOn("worker-a"), NODE_A, null, null)).action);
    }

    @Test
    public void anotherRulesHoldOnThePortIsNeverRevoked() {
        PfRuleView foreign = rule(7, "Active", 3480, "172.31.1.50", 3480, 50, null);
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, null, foreign));
        assertEquals(PfPointer.Action.CONFLICT, p.action);
        FakeGateway gw = new FakeGateway();
        PfPointer.Observation o = observe(runningOn("worker-a"), NODE_A, 31494, null, foreign);
        PfPointer.Outcome out = PfPointer.execute(p, o, gw, 9, 8, "c");
        assertTrue("nothing is executed for a conflict", out.ok);
        assertTrue(gw.calls.isEmpty());
    }

    @Test
    public void aRuleTaggedForAnotherControllerIsAConflictToo() {
        PfRuleView other = rule(7, "Active", 3480, "172.31.1.50", 31494, 50, "someone-else");
        assertEquals(PfPointer.Action.CONFLICT, PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, null, other)).action);
    }

    @Test
    public void ourOwnRuleIsRecognisedByTagEvenWhenTheRowIdWasLost() {
        PfRuleView mine = rule(7, "Active", 3480, "172.31.1.10", 31494, 10, CTL);
        assertEquals(PfPointer.Action.NONE, PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, null, mine)).action);
    }

    @Test
    public void aRevokedRowIsNotACandidate() {
        PfRuleView gone = rule(7, "Revoke", 3480, "172.31.1.10", 31494, 10, CTL);
        assertEquals(PfPointer.Action.CREATE, PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, 7L, gone)).action);
    }

    @Test
    public void ruleNotActiveIsReapplied() {
        PfPointer.Plan p = PfPointer.plan(observe(runningOn("worker-a"), NODE_A, 31494, 5L, rule(5, "Add", 3480, "172.31.1.10", 31494, 10, CTL)));
        assertEquals(PfPointer.Action.REAPPLY, p.action);
    }

    @Test
    public void nodeToVmResolutionNeedsTheInternalIpAndAMatchingHostName() {
        List<NodeVm> vms = Arrays.asList(NODE_A, NODE_B, new NodeVm(12, null, "172.31.1.12"));
        assertEquals(10, NodeVm.resolve("worker-a", "172.31.1.10", vms).vmId);
        assertEquals(10, NodeVm.resolve("WORKER-A", "172.31.1.10", vms).vmId);
        assertNull("same IP, other host name", NodeVm.resolve("worker-b", "172.31.1.10", vms));
        assertNull("no VM has this address", NodeVm.resolve("worker-c", "172.31.1.99", vms));
        assertNull(NodeVm.resolve("worker-a", null, vms));
        assertEquals("a VM with no recorded host name matches on the address alone", 12, NodeVm.resolve("anything", "172.31.1.12", vms).vmId);
    }
}
