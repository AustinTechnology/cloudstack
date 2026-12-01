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
package org.apache.cloudstack.voice.phones.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.phones.PhonesService;
import org.apache.cloudstack.api.response.SuccessResponse;

@APICommand(name = "addVoicePhone", description = "Adds a Yealink deskphone to a PBX (phone/batchcreate; the PBX registers the MAC in RPS itself)", responseObject = org.apache.cloudstack.api.response.SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddVoicePhoneCmd extends BaseAsyncCmd {

    @Inject
    private PhonesService service;

    @Parameter(name = "pbxid", type = CommandType.STRING, required = true, description = "ID of the PBX")
    private String pbxid;

    @Parameter(name = "mac", type = CommandType.STRING, required = true, description = "MAC address")
    private String mac;

    @Parameter(name = "model", type = CommandType.STRING, required = true, description = "Yealink model as the PBX lists it, for example SIP-T46U")
    private String model;

    @Parameter(name = "extension", type = CommandType.STRING, required = true, description = "Extension number on that PBX")
    private String extension;

    @Parameter(name = "method", type = CommandType.STRING, required = false, description = "rps (default) or rps_fqdn")
    private String method;

    @Parameter(name = "template", type = CommandType.STRING, required = false, description = "PBX template name (default: the first YSDP_ template for the model)")
    private String template;

    @Override
    public String getEventType() {
        return PhonesService.EVENT_ADD;
    }

    @Override
    public String getEventDescription() {
        return "Adding a deskphone to a PBX";
    }

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setDisplayText(service.addPhone(pbxid, mac, model, extension, method, template));
        r.setSuccess(true);
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
