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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.ApiCommandResourceType;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SharedFSResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.FileServerSnapshotService;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotResponse;


/** Async: the guest agent call can take a while, and the portal must not wait on it. */
@APICommand(name = "createFileServerSnapshot", description = "Takes a snapshot of every share of a file server now. It shows as a Previous Version in Windows Explorer and is never pruned by the schedule.",
        responseObject = FileServerSnapshotResponse.class, entityType = {SharedFS.class}, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class CreateFileServerSnapshotCmd extends BaseAsyncCmd {
    @Inject
    private FileServerSnapshotService service;

    @Parameter(name = "fileserverid", type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long fileServerId;

    @Parameter(name = ApiConstants.DESCRIPTION, type = CommandType.STRING, length = 255, description = "A note shown next to the snapshot")
    private String description;

    public Long getFileServerId() {
        return fileServerId;
    }

    public String getDescription() {
        return description;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public Long getApiResourceId() {
        return fileServerId;
    }

    @Override
    public ApiCommandResourceType getApiResourceType() {
        return ApiCommandResourceType.SharedFS;
    }

    @Override
    public String getEventType() {
        return "FILESHARE.SNAPSHOT.CREATE";
    }

    @Override
    public String getEventDescription() {
        return "Taking a snapshot of file server " + fileServerId;
    }

    @Override
    public void execute() {
        FileServerSnapshotResponse r = service.create(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
