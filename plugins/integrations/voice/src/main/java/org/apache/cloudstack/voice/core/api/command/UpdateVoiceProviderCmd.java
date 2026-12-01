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
package org.apache.cloudstack.voice.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.core.VoiceCoreService;
import org.apache.cloudstack.voice.core.api.response.VoiceProviderResponse;

@APICommand(name = "updateVoiceProvider", description = "Updates a carrier account. A blank password leaves the stored password unchanged.", responseObject = VoiceProviderResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateVoiceProviderCmd extends BaseCmd {

    @Inject
    private VoiceCoreService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the provider")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name")
    private String name;

    @Parameter(name = "accountref", type = CommandType.STRING, required = false, description = "Carrier account reference")
    private String accountRef;

    @Parameter(name = "netsipaccount", type = CommandType.STRING, required = false, description = "NetSIP account")
    private String netsipAccount;

    @Parameter(name = "baseurl", type = CommandType.STRING, required = false, description = "Portal base URL")
    private String baseUrl;

    @Parameter(name = "username", type = CommandType.STRING, required = false, description = "Portal user name")
    private String username;

    @Parameter(name = "password", type = CommandType.STRING, required = false, description = "New portal password")
    private String password;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Whether the provider is in use")
    private Boolean enabled;

    @Override
    public void execute() {
        VoiceProviderResponse r = service.updateProvider(id, name, accountRef, netsipAccount, baseUrl, username, password, enabled);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
