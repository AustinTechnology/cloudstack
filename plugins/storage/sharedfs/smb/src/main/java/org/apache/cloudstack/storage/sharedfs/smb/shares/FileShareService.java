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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.CreateFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.DeleteFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.ListFileSharesCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.UpdateFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.response.FileShareResponse;

/** Share management of a file server (DESIGN 5). Each change runs as one job on the gateway and is recorded in the History. */
public interface FileShareService {
    FileShareResponse create(CreateFileShareCmd cmd);

    FileShareResponse update(UpdateFileShareCmd cmd);

    void delete(DeleteFileShareCmd cmd);

    ListResponse<FileShareResponse> list(ListFileSharesCmd cmd);
}
