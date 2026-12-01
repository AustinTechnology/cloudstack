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
import org.apache.cloudstack.voice.core.api.response.VoicePbxResponse;

@APICommand(name = "updateVoicePbx", description = "Updates a registered PBX. Supplying API credentials marks a PBX that was waiting for them as set up.", responseObject = VoicePbxResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateVoicePbxCmd extends BaseCmd {

    @Inject
    private VoiceCoreService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the PBX")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name")
    private String name;

    @Parameter(name = "baseurl", type = CommandType.STRING, required = false, description = "API base URL")
    private String baseUrl;

    @Parameter(name = "tlssha256", type = CommandType.STRING, required = false, description = "SHA-256 of the PBX's TLS certificate (hex)")
    private String tlsSha256;

    @Parameter(name = "apiclientid", type = CommandType.STRING, required = false, description = "Yeastar API Client ID")
    private String apiClientId;

    @Parameter(name = "apisecret", type = CommandType.STRING, required = false, description = "Yeastar API Client Secret")
    private String apiSecret;

    @Parameter(name = "adminusername", type = CommandType.STRING, required = false, description = "Administrator user name of the PBX web interface")
    private String adminUsername;

    @Override
    public void execute() {
        VoicePbxResponse r = service.updatePbx(id, name, baseUrl, tlsSha256, apiClientId, apiSecret, adminUsername);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
