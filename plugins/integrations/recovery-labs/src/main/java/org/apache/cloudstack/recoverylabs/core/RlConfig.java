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
package org.apache.cloudstack.recoverylabs.core;

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * Core-owned ConfigKeys (DESIGN 2.3). All {@code Advanced}, except the VSPC key which is {@code Secure}. The keys of other lanes (schedule, retention,
 * evidence bucket, Halo mode, billing) are registered by those lanes. Domain-scoped keys are set per customer in the stock Domain Settings tab.
 */
public final class RlConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> Mode = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.mode", "dryrun",
            "Recovery Labs write mode: off (runs are refused), dryrun (a run is planned and admitted, writes 'dry run: nothing restored' and stops) or live.", true);
    public static final ConfigKey<Boolean> Enabled = new ConfigKey<>(CATEGORY, Boolean.class, "recoverylabs.enabled", "false",
            "Customers of this domain see Recovery Labs: the list APIs return their rows. Admins are not affected.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Boolean> CustomerRunEnabled = new ConfigKey<>(CATEGORY, Boolean.class, "recoverylabs.customer.run.enabled", "false",
            "A Domain Admin may start and cancel runs of the domain's verification jobs.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> MaxConcurrentRuns = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.max.concurrent.runs", "2",
            "The admission cap on runs in progress, across all targets.", true);
    public static final ConfigKey<Integer> RunMaxMinutes = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.run.max.minutes", "240",
            "Hard deadline of a run. Teardown is forced when it is reached.", true);
    public static final ConfigKey<Integer> VmBootTimeoutMinutes = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.vm.boot.timeout.minutes", "15",
            "Default time a restored VM gets to pass its checks. A job VM may override it.", true);
    public static final ConfigKey<Double> AdmissionRamFactor = new ConfigKey<>(CATEGORY, Double.class, "recoverylabs.admission.ram.factor", "1.2",
            "A run is admitted only when the target's real free RAM less running labs and the failover reserve covers the job's RAM times this factor.", true);
    public static final ConfigKey<String> FailoverReserve = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.failover.reserve", "vcpu=0,ramgb=0,diskgb=0",
            "Capacity that admission keeps free for a failover, e.g. vcpu=70,ramgb=124,diskgb=8000. Zero until failover (phase 1b) exists.", true);
    public static final ConfigKey<String> SweeperMode = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.sweeper.mode", "alert",
            "Orphan sweeper: alert (list and alert only) or delete (delete an orphan only when pool, VMID range, tag and name prefix all match).", true);
    public static final ConfigKey<Integer> SweeperGraceMinutes = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.sweeper.grace.minutes", "60",
            "Only resources older than this are swept.", true);
    public static final ConfigKey<String> VspcUrl = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.vspc.url", "",
            "Veeam Service Provider Console URL, used to attach a company to each backup object. Empty turns the company lookup off.", true);
    public static final ConfigKey<String> VspcApiSecret = new ConfigKey<>("Secure", String.class, "recoverylabs.vspc.apisecret", "",
            "Veeam Service Provider Console API key (stored encrypted, never shown).", true);

    public static final ConfigKey<Boolean> VbrValidateSsl = new ConfigKey<>(CATEGORY, Boolean.class, "recoverylabs.vbr.validate.ssl", "false",
            "Validate the TLS certificate of a VBR or VSPC. Off by default, like backup.plugin.veeam.validate.ssl: the appliances use their own certificates.", true);

    private RlConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Mode, Enabled, CustomerRunEnabled, MaxConcurrentRuns, RunMaxMinutes, VmBootTimeoutMinutes, AdmissionRamFactor,
            FailoverReserve, SweeperMode, SweeperGraceMinutes, VspcUrl, VspcApiSecret, VbrValidateSsl};
    }
}
