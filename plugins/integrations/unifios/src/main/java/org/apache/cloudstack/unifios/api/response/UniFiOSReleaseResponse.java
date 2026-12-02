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

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A UniFi OS Server release. */
public class UniFiOSReleaseResponse extends BaseResponse {
    @SerializedName("version")
    @Param(description = "UniFi OS Server version")
    private String version;

    @SerializedName("releasedate")
    @Param(description = "Release date from the firmware API")
    private Date releaseDate;

    @SerializedName("isdefault")
    @Param(description = "Pre-selected version")
    private Boolean isDefault;

    @SerializedName("allowed")
    @Param(description = "Whether it can be chosen at create")
    private Boolean allowed;

    public UniFiOSReleaseResponse() {
        setObjectName("unifiosrelease");
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String v) {
        this.version = v;
    }

    public Date getReleaseDate() {
        return releaseDate;
    }

    public void setReleaseDate(Date v) {
        this.releaseDate = v;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public void setIsDefault(Boolean v) {
        this.isDefault = v;
    }

    public Boolean getAllowed() {
        return allowed;
    }

    public void setAllowed(Boolean v) {
        this.allowed = v;
    }
}
