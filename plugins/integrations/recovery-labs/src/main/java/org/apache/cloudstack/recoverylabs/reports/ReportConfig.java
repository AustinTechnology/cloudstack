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
package org.apache.cloudstack.recoverylabs.reports;

import org.apache.cloudstack.framework.config.ConfigKey;

/** The reports lane's own keys (DESIGN 2.3 leaves each lane to register its own). Both are {@code Advanced} and dynamic. */
public final class ReportConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> HaloMode = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.halo.mode", "dryrun",
            "Recovery Labs Halo notes: off, dryrun (the report records 'dry run: nothing sent' and the text it would have sent) or live. "
                    + "The effective mode is the lower of this key and halopsa.tickets.mode.", true);
    public static final ConfigKey<Integer> RetentionReportDays = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.retention.report.days", "400",
            "Days a Recovery Labs report is kept. Only the report is removed: the evidence it names has its own retention.", true);

    private ReportConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {HaloMode, RetentionReportDays};
    }
}
