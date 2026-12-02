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
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SharedFSResponse;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.FileSharesListCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.FileServerSnapshotService;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotResponse;

/**  */
@APICommand(name = "listFileServerSnapshots", description = "Lists the snapshots of a file server, newest first",
        responseObject = FileServerSnapshotResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin, RoleType.User})
public class ListFileServerSnapshotsCmd extends FileSharesListCmd {
    @Inject
    private FileServerSnapshotService service;

    @Parameter(name = "fileserverid", type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long fileServerId;

    @Parameter(name = ApiConstants.ID, type = CommandType.STRING, description = "Only the snapshot with this ID")
    private String id;

    @Parameter(name = "kind", type = CommandType.STRING, description = "Only scheduled or only manual snapshots")
    private String kind;

    public Long getFileServerId() {
        return fileServerId;
    }

    public String getId() {
        return id;
    }

    public String getKind() {
        return kind;
    }

    @Override
    public void execute() {
        respondPage(service.list(this));
    }
}
