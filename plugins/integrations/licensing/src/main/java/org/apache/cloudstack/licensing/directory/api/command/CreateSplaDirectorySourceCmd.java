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
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectorySourceResponse;

@APICommand(name = "createSplaDirectorySource", description = "Counts a domain's users from an Entra group (one group per customer and product)", responseObject = SplaDirectorySourceResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateSplaDirectorySourceCmd extends BaseCmd {

    @Inject
    private SplaDirectoryService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "Domain ID")
    private String domainId;

    @Parameter(name = "tenantid", type = CommandType.STRING, required = true, description = "Entra tenant id (GUID)")
    private String tenantId;

    @Parameter(name = "groupid", type = CommandType.STRING, required = true, description = "Entra group id (GUID)")
    private String groupId;

    @Parameter(name = "groupname", type = CommandType.STRING, required = false, description = "Group name, for display")
    private String groupName;

    @Parameter(name = "productkeys", type = CommandType.STRING, required = false, description = "Products counted by this group, comma separated (default rds.sal)")
    private String productKeys;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Daily reads on (default true)")
    private Boolean enabled;

    @Override
    public void execute() {
        SplaDirectorySourceResponse r = service.createSource(domainId, tenantId, groupId, groupName, productKeys, enabled);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
