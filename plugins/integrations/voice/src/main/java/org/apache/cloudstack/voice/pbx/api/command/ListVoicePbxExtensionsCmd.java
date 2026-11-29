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
package org.apache.cloudstack.voice.pbx.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd.CommandType;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;
import org.apache.cloudstack.voice.pbx.PbxService;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxExtensionResponse;

@APICommand(name = "listVoicePbxExtensions", description = "Extensions of a PBX (display cache of the last poll)", responseObject = VoicePbxExtensionResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListVoicePbxExtensionsCmd extends VoiceListCmd {
    @Inject
    private PbxService service;

    @Parameter(name = "pbxid", type = CommandType.STRING, required = true, description = "ID of the PBX")
    private String pbxid;

    @Override
    public void execute() {
        respond(service.listExtensions(pbxid));
    }
}
