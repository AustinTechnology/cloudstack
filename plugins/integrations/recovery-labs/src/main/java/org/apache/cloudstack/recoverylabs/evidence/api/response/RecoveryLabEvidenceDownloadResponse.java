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
package org.apache.cloudstack.recoverylabs.evidence.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** How to fetch one artefact: a presigned URL when the bucket has a public endpoint, otherwise the bytes themselves. */
public class RecoveryLabEvidenceDownloadResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the evidence")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the artefact")
    private String name;

    @SerializedName("contenttype")
    @Param(description = "Content type")
    private String contentType;

    @SerializedName("size")
    @Param(description = "Size in bytes")
    private Long size;

    @SerializedName("sha256")
    @Param(description = "SHA-256 the content was verified against")
    private String sha256;

    @SerializedName("delivery")
    @Param(description = "presigned (use url) or streamed (use content)")
    private String delivery;

    @SerializedName("url")
    @Param(description = "Presigned download URL, valid for 10 minutes")
    private String url;

    @SerializedName("content")
    @Param(description = "The content, Base64 encoded (streamed delivery, up to 16 MiB)")
    private String content;

    public RecoveryLabEvidenceDownloadResponse() {
        setObjectName("recoverylabevidencedownload");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setContentType(String v) {
        this.contentType = v;
    }

    public void setSize(Long v) {
        this.size = v;
    }

    public void setSha256(String v) {
        this.sha256 = v;
    }

    public void setDelivery(String v) {
        this.delivery = v;
    }

    public void setUrl(String v) {
        this.url = v;
    }

    public void setContent(String v) {
        this.content = v;
    }
}
