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
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.api.response.SuccessResponse;

@APICommand(name = "cancelSiteConnection", description = "Asks the carrier to cancel a connection on a date (irreversible at the carrier)", responseObject = SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CancelSiteConnectionCmd extends BaseAsyncCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the connection")
    private String id;

    @Parameter(name = "closedate", type = CommandType.DATE, required = true, description = "Date the service closes (yyyy-MM-dd)")
    private Date closeDate;

    @Parameter(name = "reason", type = CommandType.STRING, required = true, description = "Reason given to the carrier")
    private String reason;

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setDisplayText(siteConnectionService.cancel(id, closeDate, reason));
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public String getEventType() {
        return SiteConnectionService.EVENT_CANCEL;
    }

    @Override
    public String getEventDescription() {
        return "Cancelling site connection " + id;
    }
}
