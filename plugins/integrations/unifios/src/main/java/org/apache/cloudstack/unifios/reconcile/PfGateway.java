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

/** The CloudStack side of the STUN port-forwarding rules. The real one is {@code CloudStackPfGateway}; tests use a recording fake. */
public interface PfGateway {

    /** Every port-forwarding rule on the IP, whatever its state. */
    List<PfRuleView> rulesOn(long ipId);

    /** The CKS node VMs of the cluster with their NIC address in {@code networkId}. */
    List<NodeVm> nodeVms(long kubernetesClusterId, long networkId);

    /** {@code revokePortForwardingRule(id, apply=false)}. */
    void revoke(long ruleId);

    /**
     * Persists a new UDP rule in state Add (the CKS pattern), owned by the IP's owner, and tags it with {@code unifios.controller=<controllerUuid>}
     * and {@code unifios.cluster=<clusterUuid>}.
     *
     * @return the new rule id
     */
    long add(long ipId, int sourcePort, NodeVm target, int nodePort, long networkId, String controllerUuid, String clusterUuid);

    /** One {@code applyPortForwardingRules} pass for the IP. May throw. */
    void apply(long ipId);

    /** The rule as it is now, or null. */
    PfRuleView find(long ruleId);
}
