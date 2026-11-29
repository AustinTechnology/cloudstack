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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.halopsa.core.api.command.HaloListCmd;
import org.apache.cloudstack.halopsa.tickets.HaloTicketService;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketLinkResponse;

@APICommand(name = "listHaloTicketLinks", description = "Lists the Halo tickets CloudStack raised or linked, with their dedupe state.", responseObject = HaloTicketLinkResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListHaloTicketLinksCmd extends HaloListCmd {

    @Inject
    private HaloTicketService service;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "open, resolved_by_plugin, closed_in_halo or expired")
    private String state;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = false, description = "Halo client id")
    private Long haloClientId;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = false, description = "Resource uuid")
    private String resourceId;

    @Parameter(name = "origin", type = CommandType.STRING, required = false, description = "alert, portal, order, plugin or manual")
    private String origin;

    @Override
    public void execute() {
        respond(service.listLinks(state, haloClientId, resourceId, origin));
    }
}
