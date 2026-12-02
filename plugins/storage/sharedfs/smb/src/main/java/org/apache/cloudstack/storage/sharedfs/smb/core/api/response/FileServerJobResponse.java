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
package org.apache.cloudstack.storage.sharedfs.smb.core.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A job of a file server. The request is stored redacted and no credential is ever part of a job's response. */
public class FileServerJobResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the job")
    private String id;

    @SerializedName("fileserverid")
    @Param(description = "ID of the file server")
    private String fileServerId;

    @SerializedName("kind")
    @Param(description = "What the job does, for example bootstrap, apply, join")
    private String kind;

    @SerializedName("state")
    @Param(description = "Running, Completed, Failed or TimedOut")
    private String state;

    @SerializedName("request")
    @Param(description = "The request, redacted")
    private String request;

    @SerializedName("result")
    @Param(description = "The result or the error")
    private String result;

    @SerializedName("created")
    @Param(description = "When the job started")
    private Date created;

    @SerializedName("finished")
    @Param(description = "When the job ended")
    private Date finished;

    public FileServerJobResponse() {
        setObjectName("fileserverjob");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setFileServerId(String v) {
        this.fileServerId = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setRequest(String v) {
        this.request = v;
    }

    public void setResult(String v) {
        this.result = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }

    public void setFinished(Date v) {
        this.finished = v;
    }
}
