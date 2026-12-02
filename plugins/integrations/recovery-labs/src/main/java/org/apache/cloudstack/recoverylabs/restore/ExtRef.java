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
package org.apache.cloudstack.recoverylabs.restore;

/**
 * The {@code ext_ref} formats of the rows the restore lane writes to {@code rl_resource} (the reaper only has this string):
 * <ul>
 * <li>{@code pve:<targetId>:<vmid>} - kind {@code pve_vm}</li>
 * <li>{@code ir:<sourceId>:<labVmName>} then {@code irs:<sourceId>:<sessionId>} - kind {@code veeam_ir_session}; the first is written before the call (the id is
 * not known yet) and closed when the second exists</li>
 * <li>{@code rs:<sourceId>:<labVmName>} then {@code rss:<sourceId>:<sessionId>} - kind {@code veeam_restore_session}</li>
 * <li>{@code pub:<sourceId>:<mountId>} - kind {@code veeam_publish} (phase 1c)</li>
 * <li>{@code rbd:<targetId>:<node>:<storage>:<volume>} - kind {@code rbd_image} (the part after the target id is split again by the reaper)</li>
 * </ul>
 */
public final class ExtRef {
    public final String scheme;
    public final String[] parts;

    private ExtRef(String scheme, String[] parts) {
        this.scheme = scheme;
        this.parts = parts;
    }

    public static ExtRef parse(String ref) {
        if (ref == null) {
            return null;
        }
        int i = ref.indexOf(':');
        if (i < 0) {
            return null;
        }
        String scheme = ref.substring(0, i);
        String[] rest = ref.substring(i + 1).split(":", 2);
        return rest.length == 2 ? new ExtRef(scheme, rest) : null;
    }

    public long id() {
        return Long.parseLong(parts[0]);
    }

    public static String pve(long targetId, int vmid) {
        return "pve:" + targetId + ":" + vmid;
    }
}
