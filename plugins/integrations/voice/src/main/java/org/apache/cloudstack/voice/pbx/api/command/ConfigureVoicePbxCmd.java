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
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.BaseCmd.CommandType;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.pbx.PbxService;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxInfoResponse;

@APICommand(name = "configureVoicePbx", description = "Re-applies or extends the trunk, extensions and routes of a PBX. Idempotent by name and number: it changes nothing it did not create, and a same-named trunk with different values is a conflict.", responseObject = VoicePbxInfoResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ConfigureVoicePbxCmd extends BaseAsyncCmd {
    @Inject
    private PbxService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the PBX")
    private String id;

    @Parameter(name = "config", type = CommandType.STRING, required = false, length = 16384, description = "JSON: extensions, dids, defaultExtension, trunkSipUser or offeringId; empty re-applies the stored configuration")
    private String config;

    @Override
    public String getEventType() {
        return PbxService.EVENT_PBX_CONFIGURE;
    }

    @Override
    public String getEventDescription() {
        return "Configuring a PBX";
    }

    @Override
    public void execute() {
        VoicePbxInfoResponse r = service.configure(id, config);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
