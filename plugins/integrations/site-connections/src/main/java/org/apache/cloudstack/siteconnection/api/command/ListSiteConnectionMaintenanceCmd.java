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

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.siteconnection.SiteConnectionStore;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionMaintenanceResponse;

@APICommand(name = "listSiteConnectionMaintenance", description = "Lists current and upcoming carrier outages and scheduled maintenance on the connections the caller can see", responseObject = SiteConnectionMaintenanceResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin, RoleType.User})
public class ListSiteConnectionMaintenanceCmd extends BaseCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "siteconnectionid", type = CommandType.STRING, required = false, description = "Only this connection")
    private String connectionId;

    @Parameter(name = "includepast", type = CommandType.BOOLEAN, required = false, description = "Also list windows that ended in the last 90 days")
    private Boolean includePast;

    @Override
    public void execute() {
        List<SiteConnectionMaintenanceResponse> out = new ArrayList<>();
        for (SiteConnectionStore.Maintenance x : siteConnectionService.listMaintenance(connectionId, Boolean.TRUE.equals(includePast))) {
            out.add(siteConnectionService.createMaintenanceResponse(x));
        }
        ListResponse<SiteConnectionMaintenanceResponse> r = new ListResponse<>();
        r.setResponses(out, out.size());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
