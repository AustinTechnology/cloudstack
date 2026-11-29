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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.BaseCmd.CommandType;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.pbx.PbxService;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxInfoResponse;

@APICommand(name = "setupVoicePbx", description = "Sets up a Yeastar PSE deployed from the PSE template: activates it with the activation code (used once, not stored), generates and stores the admin password, then configures trunk, extensions and routes. Returns at once with the job id; run again with the PBX id to resume a failed setup.", responseObject = VoicePbxInfoResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class SetupVoicePbxCmd extends BaseCmd {
    @Inject
    private PbxService service;

    @Parameter(name = "vmid", type = CommandType.STRING, required = false, description = "ID of the CloudStack VM (new setup)")
    private String vmid;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of an existing PBX to resume")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the PBX (new setup)")
    private String name;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Customer domain (new setup)")
    private String domainid;

    @Parameter(name = "activationcode", type = CommandType.STRING, required = false, description = "Yeastar activation code from the partner portal. Needed until the PSE is activated; never stored")
    private String activationcode;

    @Parameter(name = "adminemail", type = CommandType.STRING, required = false, description = "E-mail address of the PBX administrator")
    private String adminemail;

    @Parameter(name = "config", type = CommandType.STRING, required = false, length = 16384, description = "JSON: extensions, dids, defaultExtension, trunkSipUser or offeringId")
    private String config;

    @Parameter(name = "ipaddress", type = CommandType.STRING, required = false, description = "Address of the PBX when the VM has no default NIC address")
    private String ipaddress;

    @Override
    public void execute() {
        VoicePbxInfoResponse r = service.setup(vmid, id, name, domainid, activationcode, adminemail, config, ipaddress);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
