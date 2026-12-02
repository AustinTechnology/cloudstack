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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.CreateFileServerSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.DeleteFileServerSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.ListFileServerSnapshotPolicyCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.ListFileServerSnapshotsCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.RestoreFileShareFromSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.UpdateFileServerSnapshotPolicyCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotPolicyResponse;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotResponse;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileShareRestoreResponse;

/** Snapshots, their policy and non-destructive restore (DESIGN 8.1, 8.2). */
public interface FileServerSnapshotService {
    FileServerSnapshotResponse create(CreateFileServerSnapshotCmd cmd);

    void delete(DeleteFileServerSnapshotCmd cmd);

    ListResponse<FileServerSnapshotResponse> list(ListFileServerSnapshotsCmd cmd);

    FileServerSnapshotPolicyResponse updatePolicy(UpdateFileServerSnapshotPolicyCmd cmd);

    ListResponse<FileServerSnapshotPolicyResponse> getPolicy(ListFileServerSnapshotPolicyCmd cmd);

    FileShareRestoreResponse restore(RestoreFileShareFromSnapshotCmd cmd);
}
