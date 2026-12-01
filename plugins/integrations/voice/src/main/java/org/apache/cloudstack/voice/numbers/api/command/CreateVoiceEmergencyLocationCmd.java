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

@APICommand(name = "createVoiceEmergencyLocation", description = "Creates an emergency (IPND) location at the carrier (OTW create wizard) with its nbn LocID, owned by a domain",
        responseObject = VoiceEmergencyLocationResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class CreateVoiceEmergencyLocationCmd extends EmergencyLocationSpecCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "Domain that owns the location")
    private String domainId;

    @Parameter(name = "numbers", type = CommandType.STRING, required = false, description = "Comma-separated numbers to move to the new location")
    private String numbers;

    @Parameter(name = "allowduplicate", type = CommandType.BOOLEAN, required = false, description = "Create even when the domain already has a location at this LocID")
    private Boolean allowDuplicate;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "Voice provider (default: the only enabled one)")
    private String providerId;

    @Parameter(name = "validateonly", type = CommandType.BOOLEAN, required = false,
            description = "Only run OTW's address validation (wizard step 1) and return its candidates in the message; nothing is created")
    private Boolean validateOnly;

    @Override
    public void execute() {
        VoiceEmergencyLocationResponse r = service.createEmergencyLocation(this, domainId, numbers, Boolean.TRUE.equals(allowDuplicate), providerId, Boolean.TRUE.equals(validateOnly));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
