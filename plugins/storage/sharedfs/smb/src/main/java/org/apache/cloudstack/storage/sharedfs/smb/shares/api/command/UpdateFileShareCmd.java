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
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.smb.shares.FileShareService;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.response.FileShareResponse;

@APICommand(name = "updateFileShare", description = "Changes the description, access based enumeration or quota of a share, and re-applies its root permission lists. "
        + "Re-applying adds entries; it never removes permissions the customer set from Explorer.",
        responseObject = FileShareResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class UpdateFileShareCmd extends BaseAsyncCmd {

    @Inject
    private FileShareService service;

    @Parameter(name = ApiConstants.ID, type = CommandType.STRING, required = true, length = 40, description = "ID of the share")
    private String id;

    @Parameter(name = ApiConstants.DESCRIPTION, type = CommandType.STRING, length = 255, description = "New description")
    private String description;

    @Parameter(name = "abe", type = CommandType.BOOLEAN, description = "Access based enumeration")
    private Boolean abe;

    @Parameter(name = "quotabytes", type = CommandType.LONG, description = "New quota in bytes (at least 1 MiB and not below the current use); 0 removes the quota")
    private Long quotaBytes;

    @Parameter(name = "fullcontrol", type = CommandType.STRING, length = 4096,
            description = "Replaces the full control list and re-applies it, comma separated. Lists that are not given stay as they are")
    private String fullControl;

    @Parameter(name = "change", type = CommandType.STRING, length = 4096, description = "Replaces the change list and re-applies it, comma separated")
    private String change;

    @Parameter(name = "read", type = CommandType.STRING, length = 4096, description = "Replaces the read list and re-applies it, comma separated")
    private String read;

    public String getId() {
        return id;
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
        return "FILESHARE.SHARE.UPDATE";
    }

    @Override
    public String getEventDescription() {
        return "Updating a file share";
    }

    @Override
    public void execute() {
        FileShareResponse r = service.update(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
