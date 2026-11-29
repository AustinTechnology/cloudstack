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

@APICommand(name = "addVoiceTeamsDirectRouting", description = "Creates a Teams Direct Routing trunk on one of the domain's SIP trunks (billable at the carrier)", responseObject = VoiceTrunkResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddVoiceTeamsDirectRoutingCmd extends BaseCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "The customer domain")
    private String domainId;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = true, description = "ID of an active teams_dr offering")
    private String offeringId;

    @Parameter(name = "siptrunk", type = CommandType.STRING, required = true, description = "SIP user of an existing trunk of that domain")
    private String sipTrunk;

    @Parameter(name = "channels", type = CommandType.INTEGER, required = true, description = "Channels (1 to 50)")
    private Integer channels;

    @Parameter(name = "alias", type = CommandType.STRING, required = false, description = "Note")
    private String alias;

    @Override
    public void execute() {
        VoiceTrunkResponse r = service.addTeamsDr(domainId, offeringId, sipTrunk, channels, alias);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
