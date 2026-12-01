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
package org.apache.cloudstack.voice.pbx.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.BaseCmd.CommandType;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.pbx.PbxService;
import org.apache.cloudstack.voice.pbx.api.response.VoiceAtaConfigResponse;

@APICommand(name = "createVoiceAtaConfig", description = "Creates (or reuses) a trunk for a Grandstream or other ATA and returns its one-time configuration sheet. The device is configured by hand.", responseObject = VoiceAtaConfigResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = true, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateVoiceAtaConfigCmd extends BaseAsyncCmd {
    @Inject
    private PbxService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "Customer domain")
    private String domainid;

    @Parameter(name = "trunkid", type = CommandType.STRING, required = false, description = "SIP user of an existing trunk of the customer; empty creates a new trunk from the offering")
    private String trunkid;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = false, description = "Rate card for a new trunk")
    private String offeringid;

    @Parameter(name = "alias", type = CommandType.STRING, required = false, description = "Device name, used as the alias of a new trunk")
    private String alias;

    @Parameter(name = "numbers", type = CommandType.STRING, required = false, description = "Numbers to route to the device, comma separated", length = 4096)
    private String numbers;

    @Parameter(name = "ipauth", type = CommandType.STRING, required = false, description = "Static public IP of the device for IP authentication (optional)")
    private String ipauth;

    @Override
    public String getEventType() {
        return PbxService.EVENT_ATA_CREATE;
    }

    @Override
    public String getEventDescription() {
        return "Creating an ATA configuration";
    }

    @Override
    public void execute() {
        VoiceAtaConfigResponse r = service.createAtaConfig(domainid, trunkid, offeringid, alias, numbers, ipauth);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
