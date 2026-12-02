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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** The outcome of restoring a share or a folder from a snapshot into a new folder. */
public class FileShareRestoreResponse extends BaseResponse {
    @SerializedName("fileserverid")
    @Param(description = "ID of the file server")
    private String fileServerId;

    @SerializedName("shareid")
    @Param(description = "ID of the share")
    private String shareId;

    @SerializedName("snapshotid")
    @Param(description = "ID of the snapshot copied from")
    private String snapshotId;

    @SerializedName("folder")
    @Param(description = "The new folder in the share that holds the restored files")
    private String folder;

    @SerializedName("path")
    @Param(description = "The folder of the share that was restored, empty for the whole share")
    private String path;

    @SerializedName("detail")
    @Param(description = "What the agent reported")
    private String detail;

    public FileShareRestoreResponse() {
        setObjectName("filesharerestore");
    }

    public void setFileServerId(String v) {
        this.fileServerId = v;
    }

    public void setShareId(String v) {
        this.shareId = v;
    }

    public void setSnapshotId(String v) {
        this.snapshotId = v;
    }

    public void setFolder(String v) {
        this.folder = v;
    }

    public void setPath(String v) {
        this.path = v;
    }

    public void setDetail(String v) {
        this.detail = v;
    }
}
