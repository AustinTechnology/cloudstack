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

public class SiteConnectionScheduleResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the schedule")
    private String id;

    @SerializedName("siteconnectionid")
    @Param(description = "ID of the connection")
    private String connectionId;

    @SerializedName("action")
    @Param(description = "Action ID")
    private String action;

    @SerializedName("intervalhours")
    @Param(description = "Hours between runs (at least 1)")
    private Integer intervalHours;

    @SerializedName("enabled")
    @Param(description = "Whether the schedule runs")
    private Boolean enabled;

    @SerializedName("nextrun")
    @Param(description = "Next run")
    private Date nextRun;

    @SerializedName("lastrun")
    @Param(description = "Last run")
    private Date lastRun;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    public SiteConnectionScheduleResponse() {
        setObjectName("siteconnectionschedule");
    }

    public void setId(String id) {
        this.id = id;
    }

    public void setConnectionId(String connectionId) {
        this.connectionId = connectionId;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public void setIntervalHours(Integer intervalHours) {
        this.intervalHours = intervalHours;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public void setNextRun(Date nextRun) {
        this.nextRun = nextRun;
    }

    public void setLastRun(Date lastRun) {
        this.lastRun = lastRun;
    }

    public void setCreated(Date created) {
        this.created = created;
    }
}
