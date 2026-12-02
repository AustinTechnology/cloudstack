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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.licensing.report.ReportService;
import org.apache.cloudstack.licensing.report.api.response.SplaAdjustmentResponse;

@APICommand(name = "createSplaReportAdjustment", description = "Records a correction to a final period; it enters the report of a later period that is not final yet", responseObject = SplaAdjustmentResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateSplaReportAdjustmentCmd extends BaseCmd {

    @Inject
    private ReportService service;

    @Parameter(name = "period", type = CommandType.STRING, required = true, description = "Open period whose report carries the adjustment")
    private String period;

    @Parameter(name = "adjustsperiod", type = CommandType.STRING, required = true, description = "Final period being corrected")
    private String adjustsPeriod;

    @Parameter(name = "productkey", type = CommandType.STRING, required = true, description = "Product key (a reportable product)")
    private String productKey;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID the correction belongs to")
    private String domainId;

    @Parameter(name = "quantity", type = CommandType.STRING, required = true, description = "Signed quantity, for example 4 or -2")
    private String quantity;

    @Parameter(name = "reason", type = CommandType.STRING, required = true, description = "Why the correction is needed")
    private String reason;

    @Override
    public void execute() {
        SplaAdjustmentResponse r = service.createAdjustment(period, adjustsPeriod, productKey, domainId, quantity, reason);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
