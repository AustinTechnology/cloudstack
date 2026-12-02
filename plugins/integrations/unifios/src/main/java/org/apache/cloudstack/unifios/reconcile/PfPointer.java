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

import java.util.List;

/**
 * The STUN port-forwarding decision and its execution (DESIGN 4.3). {@link #plan} is a pure function of what is observed; {@link #execute} does the
 * CloudStack writes: revoke and add in one apply pass, then a read-back that the new rule is Active.
 */
public final class PfPointer {

    public enum Action {
        /** Nothing to do. */
        NONE,
        /** Nothing to do yet: no running pod, or the NodePort is not known. Any existing rule is kept. */
        WAIT,
        /** There is no rule for this controller: add one. */
        CREATE,
        /** The pod moved or the rule is wrong: revoke the old rule and add a new one in one apply pass. */
        REPOINT,
        /** The rule is right but not Active (a failed earlier pass): apply the IP again. */
        REAPPLY,
        /** The pod runs on a node that has no CloudStack VM. The rule is left alone. */
        NODE_VM_MISSING,
        /** A rule that is not ours holds the port. It is never revoked. */
        CONFLICT
    }

    public static final class Plan {
        public final Action action;
        public final PfRuleView old;
        public final NodeVm target;
        public final String detail;

        Plan(Action action, PfRuleView old, NodeVm target, String detail) {
            this.action = action;
            this.old = old;
            this.target = target;
            this.detail = detail;
        }
    }

    /** What the reconcile cycle observed for one controller. */
    public static final class Observation {
        public String controllerUuid;
        public Long recordedRuleId;
        public int stunPort;
        public Integer nodePort;
        public PodView pod;
        /** The pod's node, resolved to a VM; null when the node has none. */
        public NodeVm nodeVm;
        public List<PfRuleView> rulesOnIp;
    }

    private PfPointer() {
    }

    public static Plan plan(Observation o) {
        PfRuleView ours = null;
        for (PfRuleView r : o.rulesOnIp) {
            if (!r.coversUdpPort(o.stunPort) || "Revoke".equalsIgnoreCase(r.state)) {
                continue;
            }
            boolean mine = (o.recordedRuleId != null && r.id == o.recordedRuleId) || o.controllerUuid.equals(r.controllerTag);
            if (!mine) {
                return new Plan(Action.CONFLICT, r, null, "STUN port conflict: udp " + o.stunPort + " is held by another rule");
            }
            ours = r;
        }
        if (o.pod == null || !o.pod.isRunning() || o.nodePort == null) {
            return new Plan(Action.WAIT, ours, null, null);
        }
        if (o.nodeVm == null) {
            return new Plan(Action.NODE_VM_MISSING, ours, null, "STUN: node " + o.pod.nodeName + " has no CloudStack VM");
        }
        if (ours == null) {
            return new Plan(Action.CREATE, null, o.nodeVm, null);
        }
        boolean right = o.nodeVm.ip.equals(ours.destIp) && ours.destPort == o.nodePort && ours.vmId == o.nodeVm.vmId;
        if (!right) {
            return new Plan(Action.REPOINT, ours, o.nodeVm, null);
        }
        return new Plan(ours.isActive() ? Action.NONE : Action.REAPPLY, ours, o.nodeVm, null);
    }

    /** The result of {@link #execute}. */
    public static final class Outcome {
        public final boolean ok;
        public final Long ruleId;
        public final Long oldRuleId;
        public final String error;

        Outcome(boolean ok, Long ruleId, Long oldRuleId, String error) {
            this.ok = ok;
            this.ruleId = ruleId;
            this.oldRuleId = oldRuleId;
            this.error = error;
        }
    }

    /**
     * Carries out CREATE, REPOINT or REAPPLY. A revoke, the new rule and the single apply happen in this order, so the virtual router gets one pass.
     * On a failure the rows stay as CloudStack left them and the next cycle re-applies the IP; only the exception type is reported.
     */
    public static Outcome execute(Plan p, Observation o, PfGateway gw, long ipId, long networkId, String clusterUuid) {
        Long oldId = p.old == null ? null : p.old.id;
        try {
            if (p.action == Action.REAPPLY) {
                gw.apply(ipId);
                PfRuleView now = gw.find(p.old.id);
                return now != null && now.isActive() ? new Outcome(true, p.old.id, null, null) : new Outcome(false, p.old.id, null, "rule not Active after apply");
            }
            if (p.action != Action.CREATE && p.action != Action.REPOINT) {
                return new Outcome(true, oldId, null, null);
            }
            if (p.action == Action.REPOINT) {
                gw.revoke(p.old.id);
            }
            long id = gw.add(ipId, o.stunPort, p.target, o.nodePort, networkId, o.controllerUuid, clusterUuid);
            gw.apply(ipId);
            PfRuleView now = gw.find(id);
            if (now == null || !now.isActive()) {
                return new Outcome(false, id, oldId, "new rule not Active after apply");
            }
            return new Outcome(true, id, oldId, null);
        } catch (RuntimeException e) {
            return new Outcome(false, null, oldId, e.getClass().getSimpleName());
        }
    }
}
