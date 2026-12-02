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

/** A port-forwarding rule on the cluster's ingress IP, as read from CloudStack. */
public final class PfRuleView {
    public long id;
    public String uuid;
    /** Firewall rule state: Staged, Add, Active, Revoke. */
    public String state;
    public String protocol;
    public int sourceStart;
    public int sourceEnd;
    public String destIp;
    public int destPort;
    public long vmId;
    /** Value of the {@code unifios.controller} resource tag, or null when untagged. */
    public String controllerTag;

    public boolean isActive() {
        return "Active".equalsIgnoreCase(state);
    }

    public boolean coversUdpPort(int port) {
        return "udp".equalsIgnoreCase(protocol) && sourceStart <= port && port <= sourceEnd;
    }
}
