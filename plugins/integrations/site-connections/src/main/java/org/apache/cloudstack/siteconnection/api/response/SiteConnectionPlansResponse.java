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

import java.util.List;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionPlansResponse extends BaseResponse {
    @SerializedName("siteconnectionid")
    @Param(description = "ID of the connection")
    private String connectionId;

    @SerializedName("current")
    @Param(description = "Current plan")
    private SiteConnectionPlanResponse current;

    @SerializedName("available")
    @Param(description = "Plans the service can change to")
    private List<SiteConnectionPlanResponse> available;

    @SerializedName("pending")
    @Param(description = "Plan changes waiting to apply")
    private List<SiteConnectionPlanResponse> pending;

    @SerializedName("unavailablereason")
    @Param(description = "Why plan changes are not available through the API")
    private String unavailableReason;

    @SerializedName("note")
    @Param(description = "Carrier note")
    private String note;

    public SiteConnectionPlansResponse() {
        setObjectName("siteconnectionplans");
    }

    public void setConnectionId(String connectionId) {
        this.connectionId = connectionId;
    }

    public String getConnectionId() {
        return connectionId;
    }

    public void setCurrent(SiteConnectionPlanResponse current) {
        this.current = current;
    }

    public SiteConnectionPlanResponse getCurrent() {
        return current;
    }

    public void setAvailable(List<SiteConnectionPlanResponse> available) {
        this.available = available;
    }

    public List<SiteConnectionPlanResponse> getAvailable() {
        return available;
    }

    public void setPending(List<SiteConnectionPlanResponse> pending) {
        this.pending = pending;
    }

    public List<SiteConnectionPlanResponse> getPending() {
        return pending;
    }

    public void setUnavailableReason(String unavailableReason) {
        this.unavailableReason = unavailableReason;
    }

    public String getUnavailableReason() {
        return unavailableReason;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getNote() {
        return note;
    }
}
