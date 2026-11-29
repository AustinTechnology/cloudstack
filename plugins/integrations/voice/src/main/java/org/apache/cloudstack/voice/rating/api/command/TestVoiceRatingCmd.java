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
import org.apache.cloudstack.voice.rating.api.response.VoiceRatingTestResponse;

@APICommand(name = "testVoiceRating", description = "Rates pasted OTW CDR lines with an offering (or a trunk's offering at each call time) and shows category and charge. Stores nothing", responseObject = VoiceRatingTestResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class TestVoiceRatingCmd extends VoiceListCmd {

    @Inject
    private VoiceRatingManager service;

    @Parameter(name = "cdrlines", type = CommandType.STRING, required = true, description = "CDR lines: Call ID,Date Time,Source,Destination,Duration,State,Direction,Rateplan,Price,...", length = 200000)
    private String cdrLines;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = false, description = "Offering to rate with")
    private String offeringId;

    @Parameter(name = "trunkid", type = CommandType.STRING, required = false, description = "Or a trunk: the offering in force at each call")
    private String trunkId;

    @Override
    public void execute() {
        respond(service.testRating(cdrLines, offeringId, trunkId));
    }
}
