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

import com.cloud.utils.exception.CloudRuntimeException;

/** What a verifier is called in {@code VerifierRef.id}: {@code <target id>/<node>/<vmid>/<run id>}. The resource log keeps the first three parts. */
public final class VerifierId {
    public final long targetId;
    public final String node;
    public final String vmid;
    public final long runId;

    public VerifierId(long targetId, String node, String vmid, long runId) {
        this.targetId = targetId;
        this.node = node;
        this.vmid = vmid;
        this.runId = runId;
    }

    /** The write-ahead log reference of the verifier VM. */
    public String extRef() {
        return targetId + "/" + node + "/" + vmid;
    }

    /** The name of the VM; the only name this lane will delete. */
    public static String vmName(long runId) {
        return "rl-" + runId + "-verifier";
    }

    @Override
    public String toString() {
        return extRef() + "/" + runId;
    }

    public static VerifierId parse(String id) {
        String[] p = id == null ? new String[0] : id.split("/");
        if (p.length != 4) {
            throw new CloudRuntimeException("Not a verifier reference: " + id);
        }
        try {
            return new VerifierId(Long.parseLong(p[0]), p[1], p[2], Long.parseLong(p[3]));
        } catch (NumberFormatException e) {
            throw new CloudRuntimeException("Not a verifier reference: " + id);
        }
    }

    /** Parses a resource-log reference, {@code <target id>/<node>/<vmid>}, for the run that owns the row. */
    public static VerifierId parseExtRef(String extRef, long runId) {
        String[] p = extRef == null ? new String[0] : extRef.split("/");
        if (p.length != 3) {
            throw new CloudRuntimeException("Not a verifier resource reference: " + extRef);
        }
        try {
            return new VerifierId(Long.parseLong(p[0]), p[1], p[2], runId);
        } catch (NumberFormatException e) {
            throw new CloudRuntimeException("Not a verifier resource reference: " + extRef);
        }
    }
}
