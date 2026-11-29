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

@APICommand(name = "updateVoiceTrunk", description = "Changes a SIP trunk's alias, caller ID, subnets, IP authentication, channel limit or geo-IP list", responseObject = VoiceTrunkResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class UpdateVoiceTrunkCmd extends BaseCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the trunk")
    private String id;

    @Parameter(name = "alias", type = CommandType.STRING, required = false, description = "Alias")
    private String alias;

    @Parameter(name = "callerid", type = CommandType.STRING, required = false, description = "Caller ID number")
    private String callerId;

    @Parameter(name = "subnets", type = CommandType.STRING, required = false, description = "Allowed subnets, comma separated; empty clears", length = 1024)
    private String subnets;

    @Parameter(name = "ipauth", type = CommandType.STRING, required = false, description = "IP authentication; empty clears", length = 1024)
    private String ipAuth;

    @Parameter(name = "channels", type = CommandType.INTEGER, required = false, description = "Channel limit; 0 clears")
    private Integer channels;

    @Parameter(name = "geoip", type = CommandType.STRING, required = false, description = "Geo-IP allow list; empty clears", length = 256)
    private String geoip;

    @Parameter(name = "cidprivacy", type = CommandType.BOOLEAN, required = false, description = "Caller ID privacy")
    private Boolean cidPrivacy;

    @Parameter(name = "cidmask", type = CommandType.BOOLEAN, required = false, description = "Caller ID mask")
    private Boolean cidMask;

    @Override
    public void execute() {
        VoiceTrunkResponse r = service.updateTrunk(id, alias, callerId, subnets, ipAuth, channels, geoip, cidPrivacy, cidMask);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
