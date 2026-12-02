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
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryTestResponse;

@APICommand(name = "testSplaDirectorySource", description = "Reads one count from Microsoft Graph and returns it without storing it; needs directory mode live", responseObject = SplaDirectoryTestResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class TestSplaDirectorySourceCmd extends BaseCmd {

    @Inject
    private SplaDirectoryService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Source ID (or give tenantid and groupid)")
    private String id;

    @Parameter(name = "tenantid", type = CommandType.STRING, required = false, description = "Entra tenant id (GUID)")
    private String tenantId;

    @Parameter(name = "groupid", type = CommandType.STRING, required = false, description = "Entra group id (GUID)")
    private String groupId;

    @Override
    public void execute() {
        SplaDirectoryTestResponse r = service.testSource(id, tenantId, groupId);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
