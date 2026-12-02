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
package org.apache.cloudstack.licensing.core;

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * Core-owned ConfigKeys (DESIGN 2.3). All are {@code Advanced}. Lane keys (directory mode, Graph app, report due day, billing start and live) are
 * registered by their lanes; core registers only these three.
 */
public final class LicensingConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Boolean> Enabled = new ConfigKey<>(CATEGORY, Boolean.class, "licensing.enabled", "true",
            "Licensing (SPLA) sampler and daily evaluator on or off. Reads of existing data keep working when off.", true);

    public static final ConfigKey<Integer> SampleIntervalMinutes = new ConfigKey<>(CATEGORY, Integer.class, "licensing.sample.interval.minutes", "60",
            "Minutes between samples of the VM records. The sampler runs on one management server at a time. 0 stops sampling.", true);

    public static final ConfigKey<Boolean> CustomerViewEnabled = new ConfigKey<>(CATEGORY, Boolean.class, "licensing.customer.view.enabled", "false",
            "Customers (Domain Admins and Users of this domain) can read their own licence products, assignments and usage. Read only; never shows host cores, other customers, prices or directory settings.",
            true, ConfigKey.Scope.Domain);

    private LicensingConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Enabled, SampleIntervalMinutes, CustomerViewEnabled};
    }
}
