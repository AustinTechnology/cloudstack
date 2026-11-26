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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionScheduleResponse;

@APICommand(name = "updateSiteConnectionSchedule", description = "Changes the interval of a recurring diagnostic or pauses it", responseObject = SiteConnectionScheduleResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin, RoleType.User})
public class UpdateSiteConnectionScheduleCmd extends BaseCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the schedule")
    private String id;

    @Parameter(name = "intervalhours", type = CommandType.INTEGER, required = false, description = "Hours between runs, at least 1")
    private Integer intervalHours;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Run the schedule")
    private Boolean enabled;

    @Override
    public void execute() {
        SiteConnectionScheduleResponse r = siteConnectionService.createScheduleResponse(siteConnectionService.updateSchedule(id, intervalHours, enabled));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
