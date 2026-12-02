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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.DomainResponse;
import org.apache.cloudstack.recoverylabs.core.api.command.RlListCmd;
import org.apache.cloudstack.recoverylabs.reports.ReportService;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportResponse;

@APICommand(name = "listRecoveryLabReports", description = "Lists run and monthly verification reports (customers see the reports of their own domain)",
        responseObject = RecoveryLabReportResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListRecoveryLabReportsCmd extends RlListCmd {
    @Inject
    private ReportService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of the report")
    private String id;

    @Parameter(name = "runid", type = CommandType.STRING, required = false, description = "Only the reports of this run")
    private String runId;

    @Parameter(name = "kind", type = CommandType.STRING, required = false, description = "run or monthly")
    private String kind;

    @Parameter(name = "domainid", type = CommandType.UUID, entityType = DomainResponse.class, required = false, description = "Only the reports of this domain")
    private Long domainId;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "Only the reports of this calendar month, YYYY-MM (AWST)")
    private String period;

    @Override
    public void execute() {
        respond(service.listReports(id, runId, kind, domainId, period));
    }
}
