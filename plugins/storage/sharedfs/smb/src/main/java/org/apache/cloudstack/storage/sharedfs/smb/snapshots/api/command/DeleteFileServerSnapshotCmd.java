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
import org.apache.cloudstack.api.response.SuccessResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.FileServerSnapshotService;

/** Async: the guest agent call can take a while. */
@APICommand(name = "deleteFileServerSnapshot", description = "Deletes a snapshot (scheduled or manual); it disappears from Previous Versions",
        responseObject = SuccessResponse.class, entityType = {SharedFS.class}, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class DeleteFileServerSnapshotCmd extends BaseAsyncCmd {
    @Inject
    private FileServerSnapshotService service;

    @Parameter(name = ApiConstants.ID, type = CommandType.STRING, required = true, description = "ID of the snapshot (as listed by listFileServerSnapshots)")
    private String id;

    public String getId() {
        return id;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public Long getApiResourceId() {
        return null;
    }

    @Override
    public ApiCommandResourceType getApiResourceType() {
        return ApiCommandResourceType.SharedFS;
    }

    @Override
    public String getEventType() {
        return "FILESHARE.SNAPSHOT.DELETE";
    }

    @Override
    public String getEventDescription() {
        return "Deleting file server snapshot " + id;
    }

    @Override
    public void execute() {
        service.delete(this);
        setResponseObject(new SuccessResponse(getCommandName()));
    }
}
