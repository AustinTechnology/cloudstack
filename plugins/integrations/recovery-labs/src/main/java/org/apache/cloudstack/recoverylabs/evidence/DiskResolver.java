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
package org.apache.cloudstack.recoverylabs.evidence;

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Turns the disk entries the restore lane puts in {@link LabVmRef#disks} into what the worker opens. Accepted forms: {@code rbd:<pool>/<image>} and
 * {@code file:<absolute path>} (passed through), or a Proxmox volume id {@code <storage>:<volume>}, which Proxmox resolves to a path or an RBD image.
 */
final class DiskResolver {
    private DiskResolver() {
    }

    static List<String> resolve(PveRest pve, LabVmRef vm) {
        List<String> out = new ArrayList<>();
        for (String d : vm.disks) {
            if (StringUtils.isBlank(d)) {
                continue;
            }
            if (d.startsWith("rbd:") || d.startsWith("file:")) {
                out.add(d);
                continue;
            }
            int colon = d.indexOf(':');
            if (colon <= 0) {
                throw new CloudRuntimeException("Unrecognised disk reference " + d);
            }
            String storage = d.substring(0, colon);
            JsonNode r = pve.get("/nodes/" + vm.node + "/storage/" + storage + "/content/" + d, null);
            String p = r.path("path").asText("");
            if (p.isEmpty()) {
                throw new CloudRuntimeException("Proxmox gave no path for " + d);
            }
            if (p.startsWith("rbd:")) {
                String x = p.substring(4);
                int c = x.indexOf(':');
                out.add("rbd:" + (c > 0 ? x.substring(0, c) : x));
            } else {
                out.add("file:" + p);
            }
        }
        if (out.isEmpty()) {
            throw new CloudRuntimeException("the VM has no disks to read");
        }
        return out;
    }
}
