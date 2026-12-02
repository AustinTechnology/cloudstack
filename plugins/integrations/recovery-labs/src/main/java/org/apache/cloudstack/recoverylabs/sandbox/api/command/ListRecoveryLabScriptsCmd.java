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
package org.apache.cloudstack.recoverylabs.sandbox.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.recoverylabs.core.api.command.RlListCmd;
import org.apache.cloudstack.recoverylabs.sandbox.SandboxService;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabScriptResponse;

@APICommand(name = "listRecoveryLabScripts", description = "Lists the stored verifier scripts: the latest version of each, or every version. Only a Root Admin sees the body.",
        responseObject = RecoveryLabScriptResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListRecoveryLabScriptsCmd extends RlListCmd {

    @Inject
    private SandboxService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of one version of a script")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the script")
    private String name;

    @Parameter(name = "versions", type = CommandType.BOOLEAN, required = false, description = "List every version, not only the latest of each script")
    private Boolean versions;

    @Override
    public void execute() {
        respond(service.listScripts(id, name, Boolean.TRUE.equals(versions)));
    }
}
