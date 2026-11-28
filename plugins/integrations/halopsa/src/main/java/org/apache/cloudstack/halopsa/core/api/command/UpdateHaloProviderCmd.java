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
package org.apache.cloudstack.halopsa.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.core.HaloPsaCoreService;
import org.apache.cloudstack.halopsa.core.api.response.HaloProviderResponse;

@APICommand(name = "updateHaloProvider", description = "Updates the HaloPSA provider. A blank clientsecret keeps the stored secret.", responseObject = HaloProviderResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateHaloProviderCmd extends BaseCmd {

    @Inject
    private HaloPsaCoreService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the provider")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name")
    private String name;

    @Parameter(name = "baseurl", type = CommandType.STRING, required = false, description = "Halo base URL")
    private String baseUrl;

    @Parameter(name = "authurl", type = CommandType.STRING, required = false, description = "OAuth base URL")
    private String authUrl;

    @Parameter(name = "tenant", type = CommandType.STRING, required = false, description = "Halo tenant")
    private String tenant;

    @Parameter(name = "clientid", type = CommandType.STRING, required = false, description = "API application id")
    private String clientId;

    @Parameter(name = "clientsecret", type = CommandType.STRING, required = false, description = "New API application secret (stored encrypted, never returned)")
    private String clientSecret;

    @Parameter(name = "scope", type = CommandType.STRING, required = false, description = "OAuth scope")
    private String scope;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Whether to use it")
    private Boolean enabled;

    @Override
    public void execute() {
        HaloProviderResponse r = service.updateProvider(id, name, baseUrl, authUrl, tenant, clientId, clientSecret, scope, enabled);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
