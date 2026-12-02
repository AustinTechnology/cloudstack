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
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabVlanResponse;

@APICommand(name = "listRecoveryLabVlans", description = "Lists the lab VLAN pool and which run holds each VLAN", responseObject = RecoveryLabVlanResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListRecoveryLabVlansCmd extends RlListCmd {

    @Inject
    private SandboxService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of the pool entry")
    private String id;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "free, leased or quarantined")
    private String state;

    @Override
    public void execute() {
        respond(service.listVlans(id, state));
    }
}
