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

/** A CKS node VM and its address in the cluster tier. */
public final class NodeVm {
    public final long vmId;
    public final String hostName;
    public final String ip;

    public NodeVm(long vmId, String hostName, String ip) {
        this.vmId = vmId;
        this.hostName = hostName;
        this.ip = ip;
    }

    /**
     * Maps a Kubernetes node to its VM (DESIGN 4.3): the node's InternalIP must match the VM's NIC in the cluster tier, and the VM host name, when
     * known, must equal the node name. Returns null when there is no such VM (externally joined node, VM expunged, scale-in flight).
     */
    public static NodeVm resolve(String nodeName, String internalIp, List<NodeVm> vms) {
        if (internalIp == null) {
            return null;
        }
        for (NodeVm v : vms) {
            if (internalIp.equals(v.ip) && (v.hostName == null || v.hostName.equalsIgnoreCase(nodeName))) {
                return v;
            }
        }
        return null;
    }
}
