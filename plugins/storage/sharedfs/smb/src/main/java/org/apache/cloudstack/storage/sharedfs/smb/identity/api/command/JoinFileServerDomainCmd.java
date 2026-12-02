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
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerJobResponse;
import org.apache.cloudstack.storage.sharedfs.smb.identity.DirectoryService;

/**
 * Synchronous: validates, starts the join as a background file server job and returns that job (follow it with listFileServerJobs). The
 * password parameter is named {@code password} so ApiServlet and StringUtils.cleanString mask it in the management log.
 */
@APICommand(name = "joinFileServerDomain", description = "Joins a file server to your Active Directory domain. The password is used for this one join and is never stored.",
        responseObject = FileServerJobResponse.class, requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class JoinFileServerDomainCmd extends BaseCmd {

    @Inject
    private DirectoryService service;

    @Parameter(name = ApiConstants.ID, type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long id;

    @Parameter(name = "realm", type = CommandType.STRING, required = true, length = 253, description = "DNS name of the Active Directory domain, for example corp.example.com")
    private String realm;

    @Parameter(name = ApiConstants.USERNAME, type = CommandType.STRING, required = true, length = 104,
            description = "Account allowed to create computer objects in the OU (name, name@domain or DOMAIN\\name); Domain Admin is not required")
    private String username;

    @Parameter(name = ApiConstants.PASSWORD, type = CommandType.STRING, required = true, length = 255, description = "Password of that account; used for this join only")
    private String password;

    @Parameter(name = "ou", type = CommandType.STRING, length = 255, description = "Organisational unit for the computer account, as a DN or a path; default: the domain's default computers container")
    private String ou;

    @Parameter(name = "admingroup", type = CommandType.STRING, length = 128, description = "Optional group (Group or DOMAIN\\Group) that gets full control on every new share root")
    private String adminGroup;

    public Long getId() {
        return id;
    }

    public String getRealm() {
        return realm;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String getOu() {
        return ou;
    }

    public String getAdminGroup() {
        return adminGroup;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        FileServerJobResponse r = service.join(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
