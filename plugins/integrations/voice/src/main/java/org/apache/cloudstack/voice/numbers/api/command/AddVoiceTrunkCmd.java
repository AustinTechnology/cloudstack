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
import org.apache.cloudstack.voice.numbers.api.response.VoiceTrunkSecretResponse;

@APICommand(name = "addVoiceTrunk", description = "Creates a SIP trunk from an offering and returns its generated password (it can be revealed again later)", responseObject = VoiceTrunkSecretResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = true, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddVoiceTrunkCmd extends BaseCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "The customer domain")
    private String domainId;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = true, description = "ID of an active SIP offering")
    private String offeringId;

    @Parameter(name = "alias", type = CommandType.STRING, required = false, description = "Alias")
    private String alias;

    @Parameter(name = "callerid", type = CommandType.STRING, required = false, description = "Caller ID number")
    private String callerId;

    @Parameter(name = "subnets", type = CommandType.STRING, required = false, description = "Allowed subnets, comma separated (a bare IP becomes /32)", length = 1024)
    private String subnets;

    @Parameter(name = "ipauth", type = CommandType.STRING, required = false, description = "IP authentication, comma separated", length = 1024)
    private String ipAuth;

    @Parameter(name = "channels", type = CommandType.INTEGER, required = false, description = "Channel limit")
    private Integer channels;

    @Parameter(name = "geoip", type = CommandType.STRING, required = false, description = "Geo-IP allow list, comma separated ISO codes", length = 256)
    private String geoip;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "Carrier provider (default: the only enabled one)")
    private String providerId;

    @Override
    public void execute() {
        VoiceTrunkSecretResponse r = service.addTrunk(domainId, offeringId, alias, callerId, subnets, ipAuth, channels, geoip, providerId);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
