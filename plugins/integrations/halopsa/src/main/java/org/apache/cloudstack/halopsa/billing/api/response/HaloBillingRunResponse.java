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
package org.apache.cloudstack.halopsa.billing.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloBillingRunResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Id of the run")
    private String id;

    @SerializedName("kind")
    @Param(description = "monthly or correction")
    private String kind;

    @SerializedName("period")
    @Param(description = "Period yyyy-MM")
    private String period;

    @SerializedName("serviceperiod")
    @Param(description = "Service period in GMT usage days and AWST")
    private String servicePeriod;

    @SerializedName("mode")
    @Param(description = "Effective mode when the run was created")
    private String mode;

    @SerializedName("usagecompletethrough")
    @Param(description = "Usage server last successful job")
    private Date usageCompleteThrough;

    @SerializedName("state")
    @Param(description = "Run state")
    private String state;

    @SerializedName("supersedesrunid")
    @Param(description = "Run this one corrects")
    private String supersedesRunId;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    @SerializedName("approved")
    @Param(description = "Approved")
    private Date approved;

    @SerializedName("approvedby")
    @Param(description = "User id that approved")
    private Long approvedBy;

    @SerializedName("applied")
    @Param(description = "Applied")
    private Date applied;

    @SerializedName("totals")
    @Param(description = "Totals, exceptions and unmapped usage (JSON)")
    private String totals;

    @SerializedName("error")
    @Param(description = "Failure reason")
    private String error;

    public HaloBillingRunResponse() {
        setObjectName("halobillingrun");
    }

    public String getId() {
        return id;
    }

    public void setId(String v) {
        this.id = v;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public String getPeriod() {
        return period;
    }

    public void setPeriod(String v) {
        this.period = v;
    }

    public String getServicePeriod() {
        return servicePeriod;
    }

    public void setServicePeriod(String v) {
        this.servicePeriod = v;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String v) {
        this.mode = v;
    }

    public Date getUsageCompleteThrough() {
        return usageCompleteThrough;
    }

    public void setUsageCompleteThrough(Date v) {
        this.usageCompleteThrough = v;
    }

    public String getState() {
        return state;
    }

    public void setState(String v) {
        this.state = v;
    }

    public String getSupersedesRunId() {
        return supersedesRunId;
    }

    public void setSupersedesRunId(String v) {
        this.supersedesRunId = v;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date v) {
        this.created = v;
    }

    public Date getApproved() {
        return approved;
    }

    public void setApproved(Date v) {
        this.approved = v;
    }

    public Long getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(Long v) {
        this.approvedBy = v;
    }

    public Date getApplied() {
        return applied;
    }

    public void setApplied(Date v) {
        this.applied = v;
    }

    public String getTotals() {
        return totals;
    }

    public void setTotals(String v) {
        this.totals = v;
    }

    public String getError() {
        return error;
    }

    public void setError(String v) {
        this.error = v;
    }
}
