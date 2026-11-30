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

import java.util.Date;
import java.util.List;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;
import org.apache.cloudstack.voice.rating.VoiceRatingManager;
import org.apache.cloudstack.voice.rating.api.response.VoiceTrunkOfferingResponse;

@APICommand(name = "changeVoiceTrunkOffering", description = "Moves trunks to an offering from a date-time (default now). Unbilled calls from then on are re-rated", responseObject = VoiceTrunkOfferingResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ChangeVoiceTrunkOfferingCmd extends VoiceListCmd {

    @Inject
    private VoiceRatingManager service;

    @Parameter(name = "trunkids", type = CommandType.LIST, collectionType = CommandType.STRING, required = true, description = "IDs of the trunks")
    private List<String> trunkIds;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = true, description = "ID of the offering")
    private String offeringId;

    @Parameter(name = "effective", type = CommandType.DATE, required = false, description = "When it takes effect (default now)")
    private Date effective;

    @Parameter(name = "reason", type = CommandType.STRING, required = false, description = "Why")
    private String reason;

    @Override
    public void execute() {
        respond(service.changeTrunkOffering(trunkIds, offeringId, effective, reason));
    }
}
