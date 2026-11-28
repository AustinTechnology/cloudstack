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
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketResponse;

@APICommand(name = "listHaloTickets", description = "Lists the Halo tickets of the caller's client (a Domain Admin: the client of the domain; a User: own tickets). With id, returns one ticket with its visible actions.", responseObject = HaloTicketResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListHaloTicketsCmd extends HaloListCmd {

    @Inject
    private HaloTicketService service;

    @Parameter(name = "id", type = CommandType.LONG, required = false, description = "Halo ticket id (detail view)")
    private Long id;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = false, description = "Halo client id; required for a root admin")
    private Long haloClientId;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "open (default), closed or all")
    private String state;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = false, description = "Virtual machine id: tickets linked to it")
    private String resourceId;

    @Override
    public void execute() {
        respond(service.listTickets(id, haloClientId, state, resourceId, getKeyword()));
    }
}
