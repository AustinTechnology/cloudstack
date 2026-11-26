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

public class SiteConnectionMaintenanceResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID")
    private String id;

    @SerializedName("siteconnectionid")
    @Param(description = "ID of the connection")
    private String connectionId;

    @SerializedName("siteconnectionname")
    @Param(description = "Name of the connection")
    private String connectionName;

    @SerializedName("kind")
    @Param(description = "Scheduled, Current, Carrier or NetworkEvent")
    private String kind;

    @SerializedName("title")
    @Param(description = "Title")
    private String title;

    @SerializedName("summary")
    @Param(description = "Details")
    private String summary;

    @SerializedName("status")
    @Param(description = "Carrier status")
    private String status;

    @SerializedName("start")
    @Param(description = "Start")
    private Date start;

    @SerializedName("end")
    @Param(description = "End")
    private Date end;

    @SerializedName("notified")
    @Param(description = "When the customer was emailed")
    private Date notified;

    public SiteConnectionMaintenanceResponse() {
        setObjectName("siteconnectionmaintenance");
    }

    public void setId(String id) {
        this.id = id;
    }

    public void setConnectionId(String connectionId) {
        this.connectionId = connectionId;
    }

    public void setConnectionName(String connectionName) {
        this.connectionName = connectionName;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setStart(Date start) {
        this.start = start;
    }

    public void setEnd(Date end) {
        this.end = end;
    }

    public void setNotified(Date notified) {
        this.notified = notified;
    }
}
