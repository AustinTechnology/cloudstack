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
package org.apache.cloudstack.licensing.engine;

import java.util.Set;
import java.util.TreeSet;

/** One {@code spla_vm_day} row as the evaluator sees it, with the hosts the VM ran on that day. */
public final class VmDayFact {
    public long vmId;
    public String vmUuid;
    public String name;
    public long domainId;
    public String osClass = "unknown";
    public String exemptReason;
    public Integer vcpu;
    public String vcpuSource = VcpuLadder.UNKNOWN;
    public int samples;
    public int runningSamples;
    public int hours;
    public boolean gap;
    public final Set<Long> hostIds = new TreeSet<>();

    public VmDayFact() {
    }

    public VmDayFact(long vmId, String name, long domainId, String osClass, Integer vcpu, int hours, int runningSamples) {
        this.vmId = vmId;
        this.vmUuid = "vm-" + vmId;
        this.name = name;
        this.domainId = domainId;
        this.osClass = osClass;
        this.vcpu = vcpu;
        this.vcpuSource = vcpu == null ? VcpuLadder.UNKNOWN : VcpuLadder.DETAIL;
        this.hours = hours;
        this.samples = hours;
        this.runningSamples = runningSamples;
    }

    /** The VM existed on the day (a gap-filled day has hours but no samples). */
    public boolean present() {
        return hours > 0;
    }

    public boolean ranOnDay() {
        return runningSamples > 0;
    }
}
