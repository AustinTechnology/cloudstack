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
package org.apache.cloudstack.licensing.directory.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;

import org.apache.cloudstack.licensing.directory.SplaDirectoryService;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryCredentialsResponse;

@APICommand(name = "updateSplaDirectoryCredentials", description = "Sets the Graph app's client id and secret; the secret is encrypted, write only and never returned. An empty clientsecret clears it. With no parameter it only reports the state (client id, whether a secret is set, mode)", responseObject = SplaDirectoryCredentialsResponse.class, requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateSplaDirectoryCredentialsCmd extends BaseCmd {

    @Inject
    private SplaDirectoryService service;

    @Parameter(name = "clientid", type = CommandType.STRING, required = false, description = "Application (client) id of the Graph app")
    private String clientId;

    @Parameter(name = "clientsecret", type = CommandType.STRING, required = false, description = "Client secret (never returned or logged)")
    private String clientSecret;

    @Override
    public void execute() {
        SplaDirectoryCredentialsResponse r = service.updateCredentials(clientId, clientSecret);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
