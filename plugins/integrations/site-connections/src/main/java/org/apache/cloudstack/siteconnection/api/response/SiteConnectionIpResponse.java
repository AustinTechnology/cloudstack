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

public class SiteConnectionIpResponse extends BaseResponse {
    @SerializedName("ip")
    @Param(description = "IP address or prefix")
    private String ip;

    @SerializedName("type")
    @Param(description = "Carrier address type, e.g. interface or routed")
    private String type;

    @SerializedName("rdns")
    @Param(description = "Reverse DNS name")
    private String rdns;

    public SiteConnectionIpResponse() {
        setObjectName("ipaddress");
    }

    public void setIp(String ip) {
        this.ip = ip;
    }

    public String getIp() {
        return ip;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getType() {
        return type;
    }

    public void setRdns(String rdns) {
        this.rdns = rdns;
    }

    public String getRdns() {
        return rdns;
    }
}
