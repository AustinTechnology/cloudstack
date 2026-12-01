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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.phones.PhonesService;
import org.apache.cloudstack.voice.core.api.response.VoiceSecretResponse;

@APICommand(name = "getVoicePhoneRpsPin", description = "Reads the RPS PIN of a (legacy) Yealink phone from its PBX. Not stored; each read is an event.", responseObject = VoiceSecretResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = true, since = "4.23.0",
        authorized = {RoleType.Admin})
public class GetVoicePhoneRpsPinCmd extends BaseCmd {

    @Inject
    private PhonesService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the phone")
    private String id;

    @Override
    public void execute() {
        VoiceSecretResponse r = service.getRpsPin(id);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
