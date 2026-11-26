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

import java.util.Date;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionScheduleResponse;

@APICommand(name = "createSiteConnectionSchedule", description = "Runs a diagnostic on a connection every N hours (at least 1). Actions that interrupt the service can only be scheduled by administrators", responseObject = SiteConnectionScheduleResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin, RoleType.User})
public class CreateSiteConnectionScheduleCmd extends BaseCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the connection")
    private String id;

    @Parameter(name = "action", type = CommandType.STRING, required = true, description = "Action ID from listSiteConnectionActions")
    private String action;

    @Parameter(name = "intervalhours", type = CommandType.INTEGER, required = true, description = "Hours between runs, at least 1")
    private Integer intervalHours;

    @Parameter(name = "startdate", type = CommandType.DATE, required = false, description = "First run (default: in a minute)")
    private Date startDate;

    @Override
    public void execute() {
        SiteConnectionScheduleResponse r = siteConnectionService.createScheduleResponse(siteConnectionService.createSchedule(id, action, intervalHours, startDate));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

}
