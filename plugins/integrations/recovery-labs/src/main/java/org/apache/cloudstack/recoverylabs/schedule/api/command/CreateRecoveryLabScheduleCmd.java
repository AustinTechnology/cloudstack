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
package org.apache.cloudstack.recoverylabs.schedule.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.schedule.ScheduleService;
import org.apache.cloudstack.recoverylabs.schedule.api.response.RecoveryLabScheduleResponse;

@APICommand(name = "createRecoveryLabSchedule", description = "Adds a schedule to a verification job. The cron has five fields and is read in the Recovery Labs time zone; two fires closer than the minimum interval are refused", responseObject = RecoveryLabScheduleResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class CreateRecoveryLabScheduleCmd extends BaseCmd {

    @Inject
    private ScheduleService service;

    @Parameter(name = "verificationjobid", type = CommandType.STRING, required = true, description = "ID of the verification job")
    private String verificationJobId;

    @Parameter(name = "cron", type = CommandType.STRING, required = true, description = "Five fields: minute hour day-of-month month day-of-week, for example 0 2 * * *")
    private String cron;

    @Parameter(name = "windowendminutes", type = CommandType.INTEGER, required = false, description = "The run must start within this many minutes of the fire time or it is cancelled and recorded as skipped (default 120)")
    private Integer windowEndMinutes;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "Active (default) or Paused")
    private String state;

    @Override
    public void execute() {
        ScheduleService.Params p = new ScheduleService.Params();
        p.verificationJobId = verificationJobId;
        p.cron = cron;
        p.windowEndMinutes = windowEndMinutes;
        p.state = state;
        RecoveryLabScheduleResponse r = service.createSchedule(p);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
