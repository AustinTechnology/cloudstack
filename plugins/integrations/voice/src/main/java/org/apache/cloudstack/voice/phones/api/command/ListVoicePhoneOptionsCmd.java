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
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneOptionsResponse;

@APICommand(name = "listVoicePhoneOptions", description = "The choices for the deskphone forms, read from one PBX: Yealink models, extensions (with the phones they already have) and, for a model, its provisioning methods and templates",
        responseObject = VoicePhoneOptionsResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class ListVoicePhoneOptionsCmd extends BaseCmd {

    @Inject
    private PhonesService service;

    @Parameter(name = "pbxid", type = CommandType.STRING, required = true, description = "ID of the PBX")
    private String pbxid;

    @Parameter(name = "model", type = CommandType.STRING, required = false, description = "A model of that PBX: adds its provisioning methods and templates")
    private String model;

    @Override
    public void execute() {
        VoicePhoneOptionsResponse r = service.listPhoneOptions(pbxid, model);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
