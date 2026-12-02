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

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One snapshot of a file server: a point in time covering every share. */
public class FileServerSnapshotResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the snapshot")
    private String id;

    @SerializedName("fileserverid")
    @Param(description = "ID of the file server")
    private String fileServerId;

    @SerializedName("gmttoken")
    @Param(description = "The Previous Versions token, @GMT-YYYY.MM.DD-HH.MM.SS in UTC")
    private String gmtToken;

    @SerializedName("kind")
    @Param(description = "scheduled or manual")
    private String kind;

    @SerializedName("state")
    @Param(description = "creating, ready, deleting or failed")
    private String state;

    @SerializedName("description")
    @Param(description = "Description given for a manual snapshot")
    private String description;

    @SerializedName("username")
    @Param(description = "Who took it, empty for the schedule")
    private String username;

    @SerializedName("created")
    @Param(description = "When the snapshot was taken")
    private Date created;

    public FileServerSnapshotResponse() {
        setObjectName("fileserversnapshot");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setFileServerId(String v) {
        this.fileServerId = v;
    }

    public void setGmtToken(String v) {
        this.gmtToken = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setUsername(String v) {
        this.username = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
