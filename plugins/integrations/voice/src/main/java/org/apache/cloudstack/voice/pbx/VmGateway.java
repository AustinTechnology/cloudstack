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
package org.apache.cloudstack.voice.pbx;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** The CloudStack side of the PBX lane: the VM behind a PSE. The only vendor-free write is {@link #stop}, used by the setup-wizard watchdog. */
public interface VmGateway {
    class Vm {
        public String uuid;
        public String name;
        /** CloudStack's VM state name: Running, Stopped, Starting, Stopping, Error and so on. */
        public String state;
        public Instant created;
        /** IPv4 address of the default NIC, or null. */
        public String ipAddress;

        public boolean running() {
            return "Running".equals(state);
        }
    }

    /** The VM, or null when it does not exist (expunged). */
    Vm find(String vmUuid);

    /**
     * Running VMs created at or after {@code since} from a template carrying {@code voice.pbx.template=yeastar_pse} that no {@code voice_pbx} row
     * tracks: a PSE deployed by hand outside the wizard (DESIGN 7.2). The existing PBX VMs predate the cut-off and are never returned.
     */
    List<Vm> untrackedPseVms(Instant since, Set<String> trackedVmUuids);

    /** Stops the VM through the same code path as the {@code stopVirtualMachine} API (not forced), as the system user. */
    void stop(String vmUuid);
}
