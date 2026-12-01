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
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyLocationResponse;

@APICommand(name = "setVoiceEmergencyLocationLocId", description = "Matches or corrects an emergency location's nbn LocID (CloudStack only; nothing is sent to the carrier)",
        responseObject = VoiceEmergencyLocationResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class SetVoiceEmergencyLocationLocIdCmd extends BaseCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the location")
    private String id;

    @Parameter(name = "locid", type = CommandType.STRING, required = false, description = "LocID (LOC + 12 digits); empty clears it")
    private String locId;

    @Parameter(name = "source", type = CommandType.STRING, required = false, description = "carbon, siteconnection, manual (default) or import")
    private String source;

    @Override
    public void execute() {
        VoiceEmergencyLocationResponse r = service.setEmergencyLocationLocId(id, locId, source);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
