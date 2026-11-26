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
package org.apache.cloudstack.siteconnection.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.api.response.SuccessResponse;

@APICommand(name = "changeSiteConnectionPlan", description = "Asks the carrier to move a connection to another speed tier (billable)", responseObject = SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ChangeSiteConnectionPlanCmd extends BaseAsyncCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the connection")
    private String id;

    @Parameter(name = "plan", type = CommandType.STRING, required = true, description = "Plan ref from listSiteConnectionPlans")
    private String plan;

    @Parameter(name = "now", type = CommandType.BOOLEAN, required = false, description = "Apply immediately where the carrier allows it (default false: next billing cycle)")
    private Boolean now;

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setDisplayText(siteConnectionService.changePlan(id, plan, Boolean.TRUE.equals(now)));
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public String getEventType() {
        return SiteConnectionService.EVENT_PLAN_CHANGE;
    }

    @Override
    public String getEventDescription() {
        return "Changing plan of site connection " + id + " to " + plan;
    }
}
