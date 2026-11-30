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
package org.apache.cloudstack.voice.ordering.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;
import org.apache.cloudstack.voice.ordering.OrderingService;
import org.apache.cloudstack.voice.ordering.api.response.VoicePortResponse;

@APICommand(name = "listVoicePorts", description = "Number ports at the carrier, read-only. Administrators see all; others see the ports linked to their own domain.", responseObject = VoicePortResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListVoicePortsCmd extends VoiceListCmd {

    @Inject
    private OrderingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of one port")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "ID of a domain")
    private String domainid;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "active, inactive or completed")
    private String state;

    @Parameter(name = "details", type = CommandType.BOOLEAN, required = false, description = "Read the status history from the carrier now when it is older than five minutes")
    private Boolean details;

    @Override
    public void execute() {
        respond(service.listPorts(id, domainid, state, Boolean.TRUE.equals(details)));
    }
}
