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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.ordering.OrderingService;
import org.apache.cloudstack.voice.ordering.api.response.VoicePortResponse;

@APICommand(name = "linkVoicePort", description = "Links a port to a domain and chooses the routing to apply when it completes. Changes nothing at the carrier.", responseObject = VoicePortResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class LinkVoicePortCmd extends BaseCmd {

    @Inject
    private OrderingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the port")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "ID of the domain the numbers will belong to")
    private String domainid;

    @Parameter(name = "routing", type = CommandType.STRING, required = false, length = 8192, description = "Destinations to apply when the port completes, JSON")
    private String routing;

    @Override
    public void execute() {
        VoicePortResponse r = service.linkPort(id, domainid, routing);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
