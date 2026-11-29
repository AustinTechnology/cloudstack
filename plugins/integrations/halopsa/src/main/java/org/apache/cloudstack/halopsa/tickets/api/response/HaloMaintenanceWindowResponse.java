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
package org.apache.cloudstack.halopsa.tickets.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

public class HaloMaintenanceWindowResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Window id")
    private String id;

    @SerializedName("scope")
    @Param(description = "global, zone, pod, cluster, host, domain or resource")
    private String scope;

    @SerializedName("scopeid")
    @Param(description = "Uuid of the scope object")
    private String scopeId;

    @SerializedName("starts")
    @Param(description = "Start")
    private Date starts;

    @SerializedName("ends")
    @Param(description = "End (exclusive)")
    private Date ends;

    @SerializedName("reason")
    @Param(description = "Reason")
    private String reason;

    @SerializedName("active")
    @Param(description = "Active now")
    private Boolean active;

    public HaloMaintenanceWindowResponse() {
        setObjectName("halomaintenancewindow");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getScopeId() {
        return scopeId;
    }

    public void setScopeId(String scopeId) {
        this.scopeId = scopeId;
    }

    public Date getStarts() {
        return starts;
    }

    public void setStarts(Date starts) {
        this.starts = starts;
    }

    public Date getEnds() {
        return ends;
    }

    public void setEnds(Date ends) {
        this.ends = ends;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }
}
