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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.CreateFileServerCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.ListFileServerHistoryCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.ListFileServerJobsCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.ListFileServersCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.UpdateFileServerCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerEventResponse;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerJobResponse;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerResponse;

/** What the commands and the lifecycle of the core lane need from the manager. */
public interface FileServerService {
    /** Refuses a create that cannot work, before any row is written. */
    void validateCreate(CreateFileServerCmd cmd);

    /** Writes the SMB detail of a file server right after the shared filesystem row exists. */
    void recordServer(long sharedFsId, CreateFileServerCmd cmd);

    FileServerResponse toResponse(long sharedFsId);

    ListResponse<FileServerResponse> list(ListFileServersCmd cmd);

    FileServerResponse update(UpdateFileServerCmd cmd);

    ListResponse<FileServerEventResponse> history(ListFileServerHistoryCmd cmd);

    ListResponse<FileServerJobResponse> jobs(ListFileServerJobsCmd cmd);

    /** Sends the desired state to the gateway again in the background (after a start or a settings change). Never throws. */
    void resyncAsync(long sharedFsId);
}
