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

/** Synchronous: starts the leave as a background job and returns it. Without credentials the file server leaves locally and the computer object stays in your directory. */
@APICommand(name = "leaveFileServerDomain", description = "Removes a file server from your Active Directory domain. With a user name and password the computer object is deleted too; without, it stays in your directory.",
        responseObject = FileServerJobResponse.class, requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class LeaveFileServerDomainCmd extends BaseCmd {

    @Inject
    private DirectoryService service;

    @Parameter(name = ApiConstants.ID, type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long id;

    @Parameter(name = ApiConstants.USERNAME, type = CommandType.STRING, length = 104, description = "Account allowed to delete the computer object; needs the password too")
    private String username;

    @Parameter(name = ApiConstants.PASSWORD, type = CommandType.STRING, length = 255, description = "Password of that account; used for this leave only")
    private String password;

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        FileServerJobResponse r = service.leave(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
