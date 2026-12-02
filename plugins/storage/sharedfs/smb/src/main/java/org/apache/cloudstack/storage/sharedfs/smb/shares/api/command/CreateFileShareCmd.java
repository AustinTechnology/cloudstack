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
package org.apache.cloudstack.storage.sharedfs.smb.shares.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SharedFSResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.smb.shares.FileShareService;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.response.FileShareResponse;

@APICommand(name = "createFileShare", description = "Creates an SMB share on a file server that is joined to the customer's directory. Without fullcontrol, the group "
        + "Domain Admins gets full control. The customer manages the rest of the permissions from Windows Explorer.",
        responseObject = FileShareResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class CreateFileShareCmd extends BaseAsyncCmd {

    @Inject
    private FileShareService service;

    @Parameter(name = "fileserverid", type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long fileServerId;

    @Parameter(name = ApiConstants.NAME, type = CommandType.STRING, required = true, length = 80,
            description = "Share name: letters, digits, dots, dashes and underscores; unique on the file server, not case sensitive")
    private String name;

    @Parameter(name = ApiConstants.DESCRIPTION, type = CommandType.STRING, length = 255, description = "Description")
    private String description;

    @Parameter(name = "abe", type = CommandType.BOOLEAN, description = "Access based enumeration: users see only what they may open. Default true")
    private Boolean abe;

    @Parameter(name = "quotabytes", type = CommandType.LONG, description = "Quota in bytes (at least 1 MiB), the size Explorer shows for the share. Default: none")
    private Long quotaBytes;

    @Parameter(name = "fullcontrol", type = CommandType.STRING, length = 4096,
            description = "Groups or users (name, DOMAIN\\name or SID) that get full control on the root of the share, comma separated. Default: Domain Admins")
    private String fullControl;

    @Parameter(name = "change", type = CommandType.STRING, length = 4096, description = "Groups or users that get change on the root of the share, comma separated")
    private String change;

    @Parameter(name = "read", type = CommandType.STRING, length = 4096, description = "Groups or users that get read on the root of the share, comma separated")
    private String read;

    public Long getFileServerId() {
        return fileServerId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Boolean getAbe() {
        return abe;
    }

    public Long getQuotaBytes() {
        return quotaBytes;
    }

    public String getFullControl() {
        return fullControl;
    }

    public String getChange() {
        return change;
    }

    public String getRead() {
        return read;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public String getEventType() {
        return "FILESHARE.SHARE.CREATE";
    }

    @Override
    public String getEventDescription() {
        return "Creating share " + name + " on a file server";
    }

    @Override
    public void execute() {
        FileShareResponse r = service.create(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
