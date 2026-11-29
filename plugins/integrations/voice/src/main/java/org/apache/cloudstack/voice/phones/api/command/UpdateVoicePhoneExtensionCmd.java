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

@APICommand(name = "updateVoicePhoneExtension", description = "Changes the extension of a deskphone on its PBX, then reprovisions it. Domain Admins need voice.selfservice.phone.extension.", responseObject = org.apache.cloudstack.api.response.SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class UpdateVoicePhoneExtensionCmd extends BaseAsyncCmd {

    @Inject
    private PhonesService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the phone")
    private String id;

    @Parameter(name = "extension", type = CommandType.STRING, required = true, description = "New extension number on the same PBX")
    private String extension;

    @Parameter(name = "reboot", type = CommandType.BOOLEAN, required = false, description = "Also reboot the phone (default false)")
    private Boolean reboot;

    @Override
    public String getEventType() {
        return PhonesService.EVENT_UPDATE;
    }

    @Override
    public String getEventDescription() {
        return "Changing a deskphone extension";
    }

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setDisplayText(service.updateExtension(id, extension, Boolean.TRUE.equals(reboot)));
        r.setSuccess(true);
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
