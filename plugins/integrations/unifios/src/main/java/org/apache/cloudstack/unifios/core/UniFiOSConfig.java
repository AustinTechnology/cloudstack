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
package org.apache.cloudstack.unifios.core;

import org.apache.cloudstack.framework.config.ConfigKey;

/** ConfigKeys of the UniFi OS plugin (DESIGN 1.2, with the section 12 review answers: the default limit is 1). All keys are {@code Advanced}. */
public final class UniFiOSConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Boolean> Enabled = new ConfigKey<>(CATEGORY, Boolean.class, "unifios.enabled", "false",
            "Per-customer rollout switch. When false, a non-root caller in this domain cannot create a UniFi OS controller or upload a backup. Existing controllers keep running and stay listable.",
            true, ConfigKey.Scope.Domain);

    public static final ConfigKey<Integer> ControllerLimit = new ConfigKey<>(CATEGORY, Integer.class, "unifios.controller.limit", "1",
            "Maximum UniFi OS controllers of a domain that are not deleted or purged. Retained (deleted) controllers do not count.",
            true, ConfigKey.Scope.Domain);

    public static final ConfigKey<Integer> ReconcileInterval = new ConfigKey<>(CATEGORY, Integer.class, "unifios.reconcile.interval", "30",
            "Seconds between reconcile passes. 0 stops the loop (emergency brake).", true, ConfigKey.Scope.Global);

    public static final ConfigKey<Integer> InformProbeInterval = new ConfigKey<>(CATEGORY, Integer.class, "unifios.inform.probe.interval", "300",
            "Seconds between inform probes per controller.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<Integer> DeleteRetentionDays = new ConfigKey<>(CATEGORY, Integer.class, "unifios.delete.retention.days", "7",
            "Days a deleted controller's volume is kept before it is purged.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<Integer> NameQuarantineDays = new ConfigKey<>(CATEGORY, Integer.class, "unifios.name.quarantine.days", "90",
            "Days a purged controller name stays unavailable.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<String> ReservedNames = new ConfigKey<>(CATEGORY, String.class, "unifios.reserved.names", "",
            "Comma separated names appended to the built-in reserved list.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<String> VersionsAllowed = new ConfigKey<>(CATEGORY, String.class, "unifios.versions.allowed", "5.1.42",
            "Comma separated UniFi OS Server versions offered at create. Every entry must be a published release.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<String> VersionDefault = new ConfigKey<>(CATEGORY, String.class, "unifios.version.default", "5.1.42",
            "Version pre-selected in the create wizard.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<Integer> BackupMaxMb = new ConfigKey<>(CATEGORY, Integer.class, "unifios.backup.max.mb", "512",
            "Largest backup file that can be uploaded for a restore, in MiB.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<Integer> SetupTimeoutMinutes = new ConfigKey<>(CATEGORY, Integer.class, "unifios.setup.timeout.minutes", "30",
            "A claim or restore still running after this many minutes becomes Error.", true, ConfigKey.Scope.Global);

    public static final ConfigKey<Boolean> BillingLive = new ConfigKey<>(CATEGORY, Boolean.class, "unifios.billing.live", "false",
            "Lets the billing meter source write to HaloPSA (read by the billing lane).", true, ConfigKey.Scope.Global);

    private UniFiOSConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Enabled, ControllerLimit, ReconcileInterval, InformProbeInterval, DeleteRetentionDays, NameQuarantineDays, ReservedNames,
            VersionsAllowed, VersionDefault, BackupMaxMb, SetupTimeoutMinutes, BillingLive};
    }
}
