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
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;
import org.apache.cloudstack.voice.numbers.VoiceNumbersService;
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyLocationResponse;

@APICommand(name = "listVoiceEmergencyLocations", description = "Emergency (IPND) locations of the caller's domains", responseObject = VoiceEmergencyLocationResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListVoiceEmergencyLocationsCmd extends VoiceListCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Only this location")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Only this domain's locations")
    private String domainId;

    @Parameter(name = "unmatched", type = CommandType.BOOLEAN, required = false, description = "Only locations without a LocID")
    private Boolean unmatched;

    @Parameter(name = "unused", type = CommandType.BOOLEAN, required = false, description = "Only locations no number uses")
    private Boolean unused;

    @Override
    public void execute() {
        respond(service.listEmergencyLocations(id, domainId, unmatched, unused));
    }
}
