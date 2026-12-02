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

import org.apache.cloudstack.framework.config.ConfigKey;

/** ConfigKeys of the restore lane (DESIGN 2.3 is core's table; a lane registers its own). All {@code Advanced}, dark by default. */
public final class RestoreConfig {
    private static final String CATEGORY = "Advanced";

    public static final String DRIVER_IR = "pve-ir";
    public static final String DRIVER_NEWVM = "pve-newvm";

    public static final ConfigKey<String> Driver = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.restore.driver", DRIVER_IR,
            "The driver that restores a Proxmox backup into a lab: pve-ir (Veeam Instant Recovery, the default) or pve-newvm (full restore to the target's restore storage, "
                    + "the fallback; needs the per-node RBD keyring symlink).", true);
    public static final ConfigKey<Boolean> LabCloneEnabled = new ConfigKey<>(CATEGORY, Boolean.class, "recoverylabs.restore.labclone.enabled", "false",
            "Test only: use the lab-clone driver, which clones a template VM instead of restoring from Veeam. For the lab acceptance on a nested Proxmox with no VBR. "
                    + "Never enable it in production.", true);
    public static final ConfigKey<Boolean> CcRecoveryEnabled = new ConfigKey<>(CATEGORY, Boolean.class, "recoverylabs.restore.ccrecovery.enabled", "false",
            "Phase 1b, not proven: allow the Proxmox drivers to restore from a cc_recovery source (a recovery VBR over a Cloud Connect repository copy).", true);
    public static final ConfigKey<Integer> RestoreTimeoutMinutes = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.restore.timeout.minutes", "30",
            "How long a restore session may take to publish or finish before the VM is marked timed out.", true);

    private RestoreConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Driver, LabCloneEnabled, CcRecoveryEnabled, RestoreTimeoutMinutes};
    }
}
