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
package org.apache.cloudstack.recoverylabs.reports.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.reports.ReportService;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportResponse;

@APICommand(name = "sendRecoveryLabReportToHalo", description = "Sends one report to Halo again as a private note, whatever the job's halo_notes says. "
        + "The effective mode is the lower of recoverylabs.halo.mode and halopsa.tickets.mode: in dry run the report records 'dry run: nothing sent' and the text.",
        responseObject = RecoveryLabReportResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class SendRecoveryLabReportToHaloCmd extends BaseCmd {
    @Inject
    private ReportService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the report")
    private String id;

    @Override
    public void execute() {
        RecoveryLabReportResponse r = service.sendToHalo(id);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
