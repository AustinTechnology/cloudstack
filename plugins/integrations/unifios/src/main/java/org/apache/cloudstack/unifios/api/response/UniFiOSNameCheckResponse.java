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

/** Answer of the name check. */
public class UniFiOSNameCheckResponse extends BaseResponse {
    @SerializedName("name")
    @Param(description = "The normalised name")
    private String name;

    @SerializedName("hostname")
    @Param(description = "The console host name for this name")
    private String hostname;

    @SerializedName("available")
    @Param(description = "Whether the name can be used")
    private Boolean available;

    @SerializedName("reason")
    @Param(description = "ok, invalid, reserved, taken or quarantined")
    private String reason;

    public UniFiOSNameCheckResponse() {
        setObjectName("unifiosnamecheck");
    }

    public String getName() {
        return name;
    }

    public void setName(String v) {
        this.name = v;
    }

    public String getHostname() {
        return hostname;
    }

    public void setHostname(String v) {
        this.hostname = v;
    }

    public Boolean getAvailable() {
        return available;
    }

    public void setAvailable(Boolean v) {
        this.available = v;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String v) {
        this.reason = v;
    }
}
