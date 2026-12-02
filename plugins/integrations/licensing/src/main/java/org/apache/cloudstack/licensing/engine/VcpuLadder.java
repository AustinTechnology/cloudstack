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

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Where a VM's core count comes from (DESIGN 4.3), recorded as {@code vcpu_source}: the VM detail {@code cpuNumber} (dynamic offerings), the fixed
 * offering's cpu, the {@code External:adopt_manifest_json} cpus; otherwise unknown. Reading the VM record instead of usage rows avoids the adopted VMs
 * whose usage events carry no CPU.
 */
public final class VcpuLadder {
    public static final String DETAIL = "detail";
    public static final String OFFERING = "offering";
    public static final String MANIFEST = "manifest";
    public static final String UNKNOWN = "unknown";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The resolved count and its source; {@code vcpu} is null when unknown. */
    public static final class Cores {
        public final Integer vcpu;
        public final String source;

        Cores(Integer vcpu, String source) {
            this.vcpu = vcpu;
            this.source = source;
        }
    }

    private VcpuLadder() {
    }

    public static Cores resolve(Integer offeringCpu, String cpuNumberDetail, String adoptManifestJson) {
        Integer d = positive(cpuNumberDetail);
        if (d != null) {
            return new Cores(d, DETAIL);
        }
        if (offeringCpu != null && offeringCpu > 0) {
            return new Cores(offeringCpu, OFFERING);
        }
        Integer m = manifestCpus(adoptManifestJson);
        if (m != null) {
            return new Cores(m, MANIFEST);
        }
        return new Cores(null, UNKNOWN);
    }

    private static Integer positive(String s) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        try {
            int n = Integer.parseInt(s.trim());
            return n > 0 ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer manifestCpus(String json) {
        if (StringUtils.isBlank(json)) {
            return null;
        }
        try {
            JsonNode n = MAPPER.readTree(json).path("cpus");
            return n.isNumber() || n.isTextual() ? positive(n.asText()) : null;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }
}
