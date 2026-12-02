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

import org.apache.cloudstack.framework.config.ConfigKey;

/** The sandbox lane's own keys (DESIGN 2.3 leaves each lane to register its own). Both are {@code Advanced} and dynamic. */
public final class SandboxConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> ReservedVlans = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.sandbox.reserved.vlans", "120,200",
            "VLAN ids (a comma list, ranges allowed) that addRecoveryLabVlans refuses because a management, storage or Ceph network uses them. VLAN 300 is always refused, "
                    + "and so is every public VLAN, guest range and network VLAN CloudStack already knows.", true);
    public static final ConfigKey<Integer> VerifierBootSeconds = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.sandbox.verifier.boot.seconds", "180",
            "How long a new verifier VM gets to start and answer its guest agent before the run fails.", true);

    private SandboxConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {ReservedVlans, VerifierBootSeconds};
    }
}
