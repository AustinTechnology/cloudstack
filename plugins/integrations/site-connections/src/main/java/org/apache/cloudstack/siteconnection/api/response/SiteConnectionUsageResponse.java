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
package org.apache.cloudstack.siteconnection.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionUsageResponse extends BaseResponse {
    @SerializedName("day")
    @Param(description = "Day (yyyy-MM-dd)")
    private String day;

    @SerializedName("download")
    @Param(description = "Bytes downloaded")
    private Long download;

    @SerializedName("upload")
    @Param(description = "Bytes uploaded")
    private Long upload;

    public SiteConnectionUsageResponse() {
        setObjectName("usage");
    }

    public void setDay(String day) {
        this.day = day;
    }

    public void setDownload(Long download) {
        this.download = download;
    }

    public void setUpload(Long upload) {
        this.upload = upload;
    }
}
