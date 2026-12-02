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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.sandbox.SandboxService;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabScriptResponse;

@APICommand(name = "createRecoveryLabScript", description = "Stores a verifier script (version 1). It runs on the verifier, or in a restored guest, as a check of type script.",
        responseObject = RecoveryLabScriptResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateRecoveryLabScriptCmd extends BaseCmd {

    @Inject
    private SandboxService service;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name of the script, as a check's params.script refers to it")
    private String name;

    @Parameter(name = "description", type = CommandType.STRING, required = false, length = 512, description = "What the script checks")
    private String description;

    @Parameter(name = "body", type = CommandType.STRING, required = true, length = 65536, description = "The script text, at most 64 KiB. Do not put passwords in it")
    private String body;

    @Parameter(name = "interpreter", type = CommandType.STRING, required = false, description = "sh (default; the verifier or a Linux guest) or powershell (a Windows guest)")
    private String interpreter;

    @Parameter(name = "timeoutsec", type = CommandType.INTEGER, required = false, description = "Seconds the script may run, 1 to 300 (default 300)")
    private Integer timeoutSec;

    @Override
    public void execute() {
        SandboxService.ScriptParams p = new SandboxService.ScriptParams();
        p.name = name;
        p.description = description;
        p.body = body;
        p.interpreter = interpreter;
        p.timeoutSec = timeoutSec;
        RecoveryLabScriptResponse r = service.createScript(p);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
