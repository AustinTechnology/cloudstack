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
package org.apache.cloudstack.recoverylabs.reports.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A report ready to show: the stored page with its evidence links resolved for ten minutes. */
public class RecoveryLabReportDownloadResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the report")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the report file")
    private String name;

    @SerializedName("contenttype")
    @Param(description = "Content type of the page")
    private String contentType;

    @SerializedName("sha256")
    @Param(description = "SHA-256 of the stored report (the stored page, before its links were resolved)")
    private String sha256;

    @SerializedName("size")
    @Param(description = "Size of the stored report in bytes")
    private Long size;

    @SerializedName("content")
    @Param(description = "The HTML of the report, with a print stylesheet")
    private String content;

    @SerializedName("url")
    @Param(description = "A presigned URL of the stored object when the evidence store has a public endpoint")
    private String url;

    public RecoveryLabReportDownloadResponse() {
        setObjectName("recoverylabreportdownload");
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

    public void setSha256(String v) {
        this.sha256 = v;
    }

    public void setSize(Long v) {
        this.size = v;
    }

    public void setContent(String v) {
        this.content = v;
    }

    public void setUrl(String v) {
        this.url = v;
    }

    public String getContentType() {
        return contentType;
    }

    public String getUrl() {
        return url;
    }

    public String getContent() {
        return content;
    }
}
