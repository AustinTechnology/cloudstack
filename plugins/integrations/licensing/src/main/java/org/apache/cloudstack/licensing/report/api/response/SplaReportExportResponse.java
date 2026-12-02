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
package org.apache.cloudstack.licensing.report.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** The export bundle of a SPLA report */
public class SplaReportExportResponse extends BaseResponse {
    @SerializedName("filename")
    @Param(description = "Suggested file name")
    private String filename;

    @SerializedName("contenttype")
    @Param(description = "application/zip")
    private String contenttype;

    @SerializedName("state")
    @Param(description = "State of the report when exported")
    private String state;

    @SerializedName("sha256")
    @Param(description = "SHA-256 of the ZIP bytes")
    private String sha256;

    @SerializedName("size")
    @Param(description = "Size of the ZIP in bytes")
    private Long size;

    @SerializedName("data")
    @Param(description = "The ZIP, base64")
    private String data;

    public SplaReportExportResponse() {
        setObjectName("splareportexport");
    }

    public void setFilename(String v) {
        this.filename = v;
    }

    public void setContenttype(String v) {
        this.contenttype = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setSha256(String v) {
        this.sha256 = v;
    }

    public void setSize(Long v) {
        this.size = v;
    }

    public void setData(String v) {
        this.data = v;
    }
}
