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
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.FileServerSnapshotService;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileShareRestoreResponse;

/** Async: copying a large share takes as long as the guest needs. */
@APICommand(name = "restoreFileShareFromSnapshot", description = "Copies a share, or one folder of it, from a snapshot into a new folder Restored-<date>-<time> at the top of the share. "
        + "Nothing is overwritten or rolled back. Single files are restored by users through Previous Versions.",
        responseObject = FileShareRestoreResponse.class, entityType = {SharedFS.class}, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class RestoreFileShareFromSnapshotCmd extends BaseAsyncCmd {
    @Inject
    private FileServerSnapshotService service;

    @Parameter(name = "shareid", type = CommandType.STRING, required = true, description = "ID of the share (as listed by listFileShares)")
    private String shareId;

    @Parameter(name = "snapshotid", type = CommandType.STRING, required = true, description = "ID of the snapshot (as listed by listFileServerSnapshots)")
    private String snapshotId;

    @Parameter(name = "path", type = CommandType.STRING, length = 1024, description = "Folder inside the share to restore, e.g. Finance/2026. Empty: the whole share")
    private String path;

    public String getShareId() {
        return shareId;
    }

    public String getSnapshotId() {
        return snapshotId;
    }

    public String getPath() {
        return path;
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
        return "FILESHARE.SNAPSHOT.RESTORE";
    }

    @Override
    public String getEventDescription() {
        return "Restoring file share " + shareId + " from snapshot " + snapshotId;
    }

    @Override
    public void execute() {
        FileShareRestoreResponse r = service.restore(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
