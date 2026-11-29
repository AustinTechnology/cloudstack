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
package org.apache.cloudstack.voice.rating.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;
import org.apache.cloudstack.voice.rating.VoiceRatingManager;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingResponse;

@APICommand(name = "listVoiceOfferings", description = "Lists Voice offerings. Admins see all; others see the offerings of their trunks", responseObject = VoiceOfferingResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListVoiceOfferingsCmd extends VoiceListCmd {

    @Inject
    private VoiceRatingManager service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of the offering")
    private String id;

    @Parameter(name = "trunktype", type = CommandType.STRING, required = false, description = "sip, teams_dr or teams_oc")
    private String trunkType;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "active or inactive")
    private String state;

    @Parameter(name = "availablefordomainid", type = CommandType.STRING, required = false, description = "Only offerings a trunk of this domain may use")
    private String availableForDomainId;

    @Override
    public void execute() {
        respond(service.listOfferings(id, getKeyword(), trunkType, state, availableForDomainId));
    }
}
