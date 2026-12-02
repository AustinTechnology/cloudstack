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
package org.apache.cloudstack.recoverylabs.schedule;

import org.apache.cloudstack.framework.config.ConfigKey;

/** The scheduler lane's keys (DESIGN 2.3). All {@code Advanced}. */
public final class ScheduleConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Boolean> CustomerScheduleEnabled = new ConfigKey<>(CATEGORY, Boolean.class, "recoverylabs.customer.schedule.enabled", "false",
            "A Domain Admin may create, pause and delete schedules of the domain's verification jobs.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> MinIntervalMinutes = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.schedule.min.interval.minutes", "60",
            "A schedule is refused when any two of its next 200 fires are closer than this many minutes.", true);
    public static final ConfigKey<String> Timezone = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.timezone", "Australia/Perth",
            "Time zone of schedules (cron fields are read in it) and of the times the Schedules page shows.", true);

    private ScheduleConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {CustomerScheduleEnabled, MinIntervalMinutes, Timezone};
    }
}
