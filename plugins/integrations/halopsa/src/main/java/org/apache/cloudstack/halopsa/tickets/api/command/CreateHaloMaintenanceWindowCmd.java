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
package org.apache.cloudstack.halopsa.tickets.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.tickets.HaloTicketService;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloMaintenanceWindowResponse;

@APICommand(name = "createHaloMaintenanceWindow", description = "Silences alert tickets for a scope between two instants.", responseObject = HaloMaintenanceWindowResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateHaloMaintenanceWindowCmd extends BaseCmd {

    @Inject
    private HaloTicketService service;

    @Parameter(name = "scope", type = CommandType.STRING, required = true, description = "global, zone, pod, cluster, host, domain or resource")
    private String scope;

    @Parameter(name = "scopeid", type = CommandType.STRING, required = false, description = "Uuid of the zone, pod, cluster, host, domain or resource (not for global)")
    private String scopeId;

    @Parameter(name = "starts", type = CommandType.STRING, required = false, description = "Start, ISO instant (default now)")
    private String starts;

    @Parameter(name = "ends", type = CommandType.STRING, required = true, description = "End, ISO instant")
    private String ends;

    @Parameter(name = "reason", type = CommandType.STRING, required = false, description = "Reason", length = 500)
    private String reason;

    @Override
    public void execute() {
        HaloMaintenanceWindowResponse r = service.createWindow(scope, scopeId, starts, ends, reason);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
