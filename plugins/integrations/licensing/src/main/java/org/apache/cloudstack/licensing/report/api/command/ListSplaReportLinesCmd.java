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
package org.apache.cloudstack.licensing.report.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.core.api.command.SplaListCmd;
import org.apache.cloudstack.licensing.report.ReportService;
import org.apache.cloudstack.licensing.report.api.response.SplaReportLineResponse;

@APICommand(name = "listSplaReportLines", description = "The lines of a report by section", responseObject = SplaReportLineResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListSplaReportLinesCmd extends SplaListCmd {

    @Inject
    private ReportService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the report")
    private String id;

    @Parameter(name = "section", type = CommandType.STRING, required = false, description = "total, customer, internal, austin_host, exempt or adjustment")
    private String section;

    @Parameter(name = "productkey", type = CommandType.STRING, required = false, description = "Product key")
    private String productKey;

    @Override
    public void execute() {
        respond(service.listLines(id, section, productKey));
    }
}
