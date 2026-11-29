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

@APICommand(name = "addVoiceProvider", description = "Registers a carrier account (OTW portal login). The password is encrypted and write-only.", responseObject = VoiceProviderResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddVoiceProviderCmd extends BaseCmd {

    @Inject
    private VoiceCoreService service;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name of the provider")
    private String name;

    @Parameter(name = "type", type = CommandType.STRING, required = false, description = "Carrier type (default otw)")
    private String type;

    @Parameter(name = "accountref", type = CommandType.STRING, required = true, description = "Carrier account reference, for OTW the customer account (for example 237082)")
    private String accountRef;

    @Parameter(name = "netsipaccount", type = CommandType.STRING, required = false, description = "NetSIP account the session must be on (for example 10624)")
    private String netsipAccount;

    @Parameter(name = "baseurl", type = CommandType.STRING, required = false, description = "Portal base URL (default https://portal.overthewire.com.au)")
    private String baseUrl;

    @Parameter(name = "username", type = CommandType.STRING, required = true, description = "Portal user name")
    private String username;

    @Parameter(name = "password", type = CommandType.STRING, required = true, description = "Portal password (stored encrypted, never returned)")
    private String password;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Whether to use it now (default true)")
    private Boolean enabled;

    @Override
    public void execute() {
        VoiceProviderResponse r = service.addProvider(name, type, accountRef, netsipAccount, baseUrl, username, password, enabled);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
