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

@APICommand(name = "removeVoicePhone", description = "Removes a deskphone from its PBX. The MAC is typed to confirm.", responseObject = org.apache.cloudstack.api.response.SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class RemoveVoicePhoneCmd extends BaseAsyncCmd {

    @Inject
    private PhonesService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the phone")
    private String id;

    @Parameter(name = "confirmation", type = CommandType.STRING, required = true, description = "The phone MAC address, typed by the administrator")
    private String confirmation;

    @Override
    public String getEventType() {
        return PhonesService.EVENT_REMOVE;
    }

    @Override
    public String getEventDescription() {
        return "Removing a deskphone from its PBX";
    }

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setDisplayText(service.removePhone(id, confirmation));
        r.setSuccess(true);
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
