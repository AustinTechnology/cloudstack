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
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketResponse;

@APICommand(name = "createHaloTicket", description = "Opens a Halo ticket for the caller's client, optionally about a virtual machine. Only when the tickets feature is live.", responseObject = HaloTicketResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class CreateHaloTicketCmd extends BaseCmd {

    @Inject
    private HaloTicketService service;

    @Parameter(name = "summary", type = CommandType.STRING, required = true, description = "Summary (100 characters)", length = 200)
    private String summary;

    @Parameter(name = "details", type = CommandType.STRING, required = false, description = "Details", length = 8000)
    private String details;

    @Parameter(name = "tickettypeid", type = CommandType.LONG, required = true, description = "Ticket type id from listHaloTicketTypes")
    private Long ticketTypeId;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = false, description = "Virtual machine id the ticket is about")
    private String resourceId;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = false, description = "Halo client id when the domain maps to more than one")
    private Long haloClientId;

    @Override
    public void execute() {
        HaloTicketResponse r = service.createTicket(summary, details, ticketTypeId, resourceId, haloClientId);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
