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

import java.time.DateTimeException;
import java.time.ZoneId;

/** What the scheduler reads from configuration; a test supplies its own. */
public interface ScheduleSettings {
    ZoneId zone();

    int minIntervalMinutes();

    boolean customerScheduleEnabled(long domainId);

    /** The production settings: the ConfigKeys of {@link ScheduleConfig}. */
    class Config implements ScheduleSettings {
        @Override
        public ZoneId zone() {
            try {
                return ZoneId.of(ScheduleConfig.Timezone.value());
            } catch (DateTimeException e) {
                return ZoneId.of(ScheduleConfig.Timezone.defaultValue());
            }
        }

        @Override
        public int minIntervalMinutes() {
            Integer v = ScheduleConfig.MinIntervalMinutes.value();
            return v == null || v < 1 ? 60 : v;
        }

        @Override
        public boolean customerScheduleEnabled(long domainId) {
            return Boolean.TRUE.equals(ScheduleConfig.CustomerScheduleEnabled.valueIn(domainId));
        }
    }
}
