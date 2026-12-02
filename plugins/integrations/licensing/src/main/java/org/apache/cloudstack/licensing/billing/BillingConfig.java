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
package org.apache.cloudstack.licensing.billing;

import org.apache.cloudstack.framework.config.ConfigKey;

/** Billing-lane ConfigKeys (DESIGN 2.3). Both are global and Advanced. */
public final class BillingConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> Start = new ConfigKey<>(CATEGORY, String.class, "licensing.billing.start", "",
            "First period (for example halo:2027-01) that Licensing supplies to HaloPSA billing. Empty means no period is ready, so nothing is billed from Licensing.", true);

    public static final ConfigKey<Boolean> Live = new ConfigKey<>(CATEGORY, Boolean.class, "licensing.billing.live", "false",
            "Allow HaloPSA to write Licensing quantities to Halo in LIVE mode. While false HaloPSA previews them (dry-run) and refuses the live write.", true);

    private BillingConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Start, Live};
    }
}
