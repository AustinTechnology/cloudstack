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
package org.apache.cloudstack.recoverylabs.spi;

/**
 * The keys of {@code TargetRef.config}, fixed here so the restore lane (which owns {@code rl_target}) and the sandbox and evidence lanes (which call the
 * target's hypervisor) agree on them without sharing code. A key that does not apply to a target kind is absent.
 */
public final class TargetConfig {
    private TargetConfig() {
    }

    /** Proxmox API base URL, for example {@code https://p3-hv03.example:8006}. */
    public static final String PVE_API = "pve.api";
    /** Lab API token id, {@code user@realm!name}. The restore lane resolves the stored (encrypted) secret into {@link #PVE_TOKEN_SECRET} in memory only. */
    public static final String PVE_TOKEN_ID = "pve.tokenid";
    public static final String PVE_TOKEN_SECRET = "pve.tokensecret";
    public static final String PVE_VALIDATE_SSL = "pve.validatessl";
    /** PVE pool, VMID range and tag that mark a lab VM (DESIGN 4.6): default {@code recoverylabs}, 990000-990999. */
    public static final String POOL = "pool";
    public static final String VMID_MIN = "vmid.min";
    public static final String VMID_MAX = "vmid.max";
    public static final String TAG = "tag";
    /** The node bridge that carries the lab VLANs. */
    public static final String BRIDGE = "bridge";
    public static final String STAGING_STORAGE = "staging.storage";
    public static final String RESTORE_STORAGE = "restore.storage";
    /** PVE VMID of the {@code rl-verifier} template. */
    public static final String VERIFIER_TEMPLATE = "verifier.template";
    /** Id of the lab worker that serves the target (evidence lane). */
    public static final String WORKER_ID = "worker.id";
}
