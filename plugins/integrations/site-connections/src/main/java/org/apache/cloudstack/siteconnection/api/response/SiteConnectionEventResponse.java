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

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionEventResponse extends BaseResponse {
    @SerializedName("timestamp")
    @Param(description = "When it happened")
    private Date timestamp;

    @SerializedName("type")
    @Param(description = "State, Carrier, Plan, Cancellation, Diagnostic, Schedule, Maintenance, Notification, Assignment or Settings")
    private String type;

    @SerializedName("description")
    @Param(description = "What happened")
    private String description;

    @SerializedName("username")
    @Param(description = "Who did it, for user actions")
    private String userName;

    public SiteConnectionEventResponse() {
        setObjectName("siteconnectionevent");
    }

    public void setTimestamp(Date timestamp) {
        this.timestamp = timestamp;
    }

    public void setType(String type) {
        this.type = type;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }
}
