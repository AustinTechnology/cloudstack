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
package org.apache.cloudstack.voice.numbers.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.numbers.VoiceNumbersService;
import org.apache.cloudstack.voice.numbers.api.response.VoiceTrunkResponse;

@APICommand(name = "addVoiceTeamsOperatorConnect", description = "Adds a Teams Operator Connect tenant as a trunk (billable per user at the carrier)", responseObject = VoiceTrunkResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddVoiceTeamsOperatorConnectCmd extends BaseCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "The customer domain")
    private String domainId;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = true, description = "ID of an active teams_oc offering")
    private String offeringId;

    @Parameter(name = "tenant", type = CommandType.STRING, required = true, description = "The Microsoft tenant domain")
    private String tenant;

    @Override
    public void execute() {
        VoiceTrunkResponse r = service.addTeamsOc(domainId, offeringId, tenant);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
