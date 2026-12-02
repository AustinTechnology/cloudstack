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
package org.apache.cloudstack.unifios.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** State of a backup upload. */
public class UniFiOSUploadResponse extends BaseResponse {
    @SerializedName("uploadid")
    @Param(description = "ID of the upload")
    private String uploadId;

    @SerializedName("state")
    @Param(description = "uploading, complete, consumed or expired")
    private String state;

    @SerializedName("chunks")
    @Param(description = "Chunks received so far")
    private Integer chunks;

    @SerializedName("kind")
    @Param(description = "unf or unifi")
    private String kind;

    public UniFiOSUploadResponse() {
        setObjectName("unifiosupload");
    }

    public String getUploadId() {
        return uploadId;
    }

    public void setUploadId(String v) {
        this.uploadId = v;
    }

    public String getState() {
        return state;
    }

    public void setState(String v) {
        this.state = v;
    }

    public Integer getChunks() {
        return chunks;
    }

    public void setChunks(Integer v) {
        this.chunks = v;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String v) {
        this.kind = v;
    }
}
