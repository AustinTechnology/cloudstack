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
import org.apache.cloudstack.halopsa.core.api.response.HaloProviderTestResponse;

@APICommand(name = "testHaloProvider", description = "Requests a token and reads Agent/me for a stored provider (by id) or for unsaved credentials. Reads only.", responseObject = HaloProviderTestResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class TestHaloProviderCmd extends BaseCmd {

    @Inject
    private HaloPsaCoreService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of a stored provider")
    private String id;

    @Parameter(name = "baseurl", type = CommandType.STRING, required = false, description = "Halo base URL (unsaved provider)")
    private String baseUrl;

    @Parameter(name = "authurl", type = CommandType.STRING, required = false, description = "OAuth base URL")
    private String authUrl;

    @Parameter(name = "tenant", type = CommandType.STRING, required = false, description = "Halo tenant")
    private String tenant;

    @Parameter(name = "clientid", type = CommandType.STRING, required = false, description = "API application id")
    private String clientId;

    @Parameter(name = "clientsecret", type = CommandType.STRING, required = false, description = "API application secret")
    private String clientSecret;

    @Parameter(name = "scope", type = CommandType.STRING, required = false, description = "OAuth scope")
    private String scope;

    @Override
    public void execute() {
        HaloProviderTestResponse r = service.testProvider(id, baseUrl, authUrl, tenant, clientId, clientSecret, scope);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
