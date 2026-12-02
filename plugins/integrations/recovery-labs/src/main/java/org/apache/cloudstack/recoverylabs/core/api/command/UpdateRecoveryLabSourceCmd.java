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
package org.apache.cloudstack.recoverylabs.core.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.core.RecoveryLabService;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabSourceResponse;

@APICommand(name = "updateRecoveryLabSource", description = "Changes a source. Leave the password out to keep the stored one.", responseObject = RecoveryLabSourceResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateRecoveryLabSourceCmd extends BaseCmd {

    @Inject
    private RecoveryLabService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the source")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the source")
    private String name;

    @Parameter(name = "kind", type = CommandType.STRING, required = false, description = "vbr (default) or cc_recovery")
    private String kind;

    @Parameter(name = "url", type = CommandType.STRING, required = false, description = "VBR REST URL, for example https://p2-vbr01.example:9419")
    private String url;

    @Parameter(name = "username", type = CommandType.STRING, required = false, description = "VBR user name. Use a dedicated account with the Restore Operator role")
    private String username;

    @Parameter(name = "password", type = CommandType.STRING, required = false, description = "VBR password (stored encrypted, never returned)")
    private String password;

    @Parameter(name = "pveextensionid", type = CommandType.STRING, required = false, description = "Veeam Proxmox plug-in extension id (default: the one the fork already uses)")
    private String pveExtensionId;

    @Parameter(name = "vspc", type = CommandType.BOOLEAN, required = false, description = "Look up the VSPC company of each backup object (needs the recoverylabs.vspc.* settings)")
    private Boolean vspc;

    @Parameter(name = "maxconcurrentrestores", type = CommandType.INTEGER, required = false, description = "Restores the source may run at once (default 2)")
    private Integer maxConcurrentRestores;

    @Parameter(name = "ccsite", type = CommandType.STRING, required = false, description = "Cloud Connect site (cc_recovery only)")
    private String ccSite;

    @Parameter(name = "copymethod", type = CommandType.STRING, required = false, description = "How the repository copy is made (cc_recovery only)")
    private String copyMethod;

    @Override
    public void execute() {
        RecoveryLabService.SourceParams p = new RecoveryLabService.SourceParams();
        p.name = name;
        p.kind = kind;
        p.url = url;
        p.username = username;
        p.password = password;
        p.pveExtensionId = pveExtensionId;
        p.vspc = vspc;
        p.maxConcurrentRestores = maxConcurrentRestores;
        p.ccSite = ccSite;
        p.copyMethod = copyMethod;
        RecoveryLabSourceResponse r = service.updateSource(id, p);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
