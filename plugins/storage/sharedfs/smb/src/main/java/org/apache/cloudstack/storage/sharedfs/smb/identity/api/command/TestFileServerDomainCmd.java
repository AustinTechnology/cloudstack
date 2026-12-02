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
package org.apache.cloudstack.storage.sharedfs.smb.identity.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SharedFSResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.smb.identity.DirectoryService;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.response.DirectoryTestResponse;

@APICommand(name = "testFileServerDomain", description = "Checks from the file server that your domain controllers can be used: DNS, the ports, the clock and, once joined, the trust. Changes nothing except the reported directory state.",
        responseObject = DirectoryTestResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class TestFileServerDomainCmd extends BaseCmd {

    @Inject
    private DirectoryService service;

    @Parameter(name = ApiConstants.ID, type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long id;

    @Parameter(name = "realm", type = CommandType.STRING, length = 253, description = "DNS name of the domain to test; default: the domain the file server is joined to")
    private String realm;

    public Long getId() {
        return id;
    }

    public String getRealm() {
        return realm;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        DirectoryTestResponse r = service.test(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
