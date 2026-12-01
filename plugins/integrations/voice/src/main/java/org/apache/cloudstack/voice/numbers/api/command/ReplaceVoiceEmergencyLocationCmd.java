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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.numbers.VoiceNumbersService;
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyLocationResponse;

@APICommand(name = "replaceVoiceEmergencyLocation", description = "Changes an emergency location's address or contact: OTW has no edit, so this creates the new location, "
        + "moves every number to it (each checked) and deletes the old one", responseObject = VoiceEmergencyLocationResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class ReplaceVoiceEmergencyLocationCmd extends EmergencyLocationSpecCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the location to replace")
    private String id;

    @Override
    public void execute() {
        VoiceEmergencyLocationResponse r = service.replaceEmergencyLocation(id, this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
