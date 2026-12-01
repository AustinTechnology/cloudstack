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
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyAddressResponse;

@APICommand(name = "searchVoiceEmergencyAddress", description = "Finds the nbn LocID of an address: the domain's own Site Connections LocIDs, then Carbon's candidates "
        + "(one carrier call, shared budget); with locid, checks a typed LocID", responseObject = VoiceEmergencyAddressResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class SearchVoiceEmergencyAddressCmd extends VoiceListCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "query", type = CommandType.STRING, required = false, description = "Free-text address, e.g. 'Level 2, 541 Hay St, Subiaco WA 6008'")
    private String query;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "The domain the location is for (its Site Connections LocIDs come first)")
    private String domainId;

    @Parameter(name = "locid", type = CommandType.STRING, required = false, description = "A LocID typed by hand: format-checked, no carrier call")
    private String locId;

    @Override
    public void execute() {
        respond(service.searchEmergencyAddress(query, domainId, locId));
    }
}
