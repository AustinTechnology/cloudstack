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

import java.util.HashSet;
import java.util.Set;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Hands out VMIDs from a target's lab range. A VMID is taken from the ids the cluster already uses and from those this server has handed out and not yet
 * released, so two restores that start at the same moment (Veeam creates the VM a while after the call) never choose the same id.
 */
public class VmidAllocator {
    private final Set<String> reserved = new HashSet<>();

    private static String key(long targetId, int vmid) {
        return targetId + ":" + vmid;
    }

    public synchronized int allocate(long targetId, Set<Integer> usedInCluster, int min, int max) {
        for (int id = min; id <= max; id++) {
            if (!usedInCluster.contains(id) && !reserved.contains(key(targetId, id))) {
                reserved.add(key(targetId, id));
                return id;
            }
        }
        throw new CloudRuntimeException("No free VMID in the lab range " + min + "-" + max + " (leftover lab VMs fill it: see Orphans)");
    }

    public synchronized void reserve(long targetId, int vmid) {
        reserved.add(key(targetId, vmid));
    }

    public synchronized void release(long targetId, int vmid) {
        reserved.remove(key(targetId, vmid));
    }
}
