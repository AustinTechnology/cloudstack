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
import org.apache.cloudstack.api.response.DomainResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.reports.ReportService;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportResponse;

@APICommand(name = "generateRecoveryLabReport", description = "Generates a report now, as a new row: the run report of a finished run (give runid), or the monthly report of a customer "
        + "(give domainid, and period, which defaults to last month). An earlier report is never replaced.", responseObject = RecoveryLabReportResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin})
public class GenerateRecoveryLabReportCmd extends BaseCmd {
    @Inject
    private ReportService service;

    @Parameter(name = "runid", type = CommandType.STRING, required = false, description = "ID of a finished run: writes its run report")
    private String runId;

    @Parameter(name = "domainid", type = CommandType.UUID, entityType = DomainResponse.class, required = false, description = "Domain of the customer: writes the monthly report")
    private Long domainId;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "Calendar month in AWST, YYYY-MM (default: last month)")
    private String period;

    @Override
    public void execute() {
        RecoveryLabReportResponse r = service.generate(runId, domainId, period);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
