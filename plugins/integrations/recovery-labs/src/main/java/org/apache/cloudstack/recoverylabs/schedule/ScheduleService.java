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

import java.util.List;

import org.apache.cloudstack.recoverylabs.schedule.api.response.RecoveryLabScheduleResponse;

/** The four schedule commands (DESIGN 12.1, #45-48). */
public interface ScheduleService {
    class Params {
        public String verificationJobId;
        public String cron;
        public Integer windowEndMinutes;
        public String state;
    }

    List<RecoveryLabScheduleResponse> listSchedules(String id, String verificationJobId, Long domainId);

    RecoveryLabScheduleResponse createSchedule(Params p);

    RecoveryLabScheduleResponse updateSchedule(String id, Params p);

    void deleteSchedule(String id);
}
