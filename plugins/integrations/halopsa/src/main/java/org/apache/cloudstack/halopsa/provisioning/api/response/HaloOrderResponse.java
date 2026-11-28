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
package org.apache.cloudstack.halopsa.provisioning.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A sales order tracked for provisioning. */
public class HaloOrderResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Id")
    private String id;

    @SerializedName("halosalesorderid")
    @Param(description = "Halo sales order id")
    private long haloSalesOrderId;

    @SerializedName("haloquoteid")
    @Param(description = "Halo quote id")
    private Long haloQuoteId;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private long haloClientId;

    @SerializedName("state")
    @Param(description = "Order state")
    private String state;

    @SerializedName("statusnote")
    @Param(description = "Why the order is in this state")
    private String statusNote;

    @SerializedName("planrevision")
    @Param(description = "Plan revision, to be passed back as expectedrevision")
    private int planRevision;

    @SerializedName("approved")
    @Param(description = "Approved in CloudStack")
    private boolean approved;

    @SerializedName("approvedby")
    @Param(description = "User id of the approver (empty for automatic approval)")
    private Long approvedBy;

    @SerializedName("approvedat")
    @Param(description = "When it was approved")
    private Date approvedAt;

    @SerializedName("haloticketid")
    @Param(description = "Halo order ticket")
    private Long haloTicketId;

    @SerializedName("failurereason")
    @Param(description = "Why the order failed")
    private String failureReason;

    @SerializedName("executionmode")
    @Param(description = "halopsa.provisioning.mode now")
    private String executionMode;

    @SerializedName("plan")
    @Param(description = "Admin only: the would-deploy plan as JSON")
    private String plan;

    @SerializedName("needsinput")
    @Param(description = "Admin only: what must be supplied or fixed, as JSON")
    private String needsInput;

    @SerializedName("jobs")
    @Param(description = "Admin only: the deploy steps and their results, as JSON")
    private String jobs;

    @SerializedName("lines")
    @Param(description = "Admin only: the order lines and how each was mapped, as JSON")
    private String lines;

    @SerializedName("overrides")
    @Param(description = "Admin only: the plan input supplied so far, as JSON")
    private String overrides;

    @SerializedName("message")
    @Param(description = "Result of the command")
    private String message;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    @SerializedName("updated")
    @Param(description = "Last change")
    private Date updated;

    public HaloOrderResponse() {
        setObjectName("haloorder");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public long getHaloSalesOrderId() {
        return haloSalesOrderId;
    }

    public void setHaloSalesOrderId(long haloSalesOrderId) {
        this.haloSalesOrderId = haloSalesOrderId;
    }

    public Long getHaloQuoteId() {
        return haloQuoteId;
    }

    public void setHaloQuoteId(Long haloQuoteId) {
        this.haloQuoteId = haloQuoteId;
    }

    public long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(long haloClientId) {
        this.haloClientId = haloClientId;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getStatusNote() {
        return statusNote;
    }

    public void setStatusNote(String statusNote) {
        this.statusNote = statusNote;
    }

    public int getPlanRevision() {
        return planRevision;
    }

    public void setPlanRevision(int planRevision) {
        this.planRevision = planRevision;
    }

    public boolean isApproved() {
        return approved;
    }

    public void setApproved(boolean approved) {
        this.approved = approved;
    }

    public Long getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(Long approvedBy) {
        this.approvedBy = approvedBy;
    }

    public Date getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Date approvedAt) {
        this.approvedAt = approvedAt;
    }

    public Long getHaloTicketId() {
        return haloTicketId;
    }

    public void setHaloTicketId(Long haloTicketId) {
        this.haloTicketId = haloTicketId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public String getExecutionMode() {
        return executionMode;
    }

    public void setExecutionMode(String executionMode) {
        this.executionMode = executionMode;
    }

    public String getPlan() {
        return plan;
    }

    public void setPlan(String plan) {
        this.plan = plan;
    }

    public String getNeedsInput() {
        return needsInput;
    }

    public void setNeedsInput(String needsInput) {
        this.needsInput = needsInput;
    }

    public String getJobs() {
        return jobs;
    }

    public void setJobs(String jobs) {
        this.jobs = jobs;
    }

    public String getLines() {
        return lines;
    }

    public void setLines(String lines) {
        this.lines = lines;
    }

    public String getOverrides() {
        return overrides;
    }

    public void setOverrides(String overrides) {
        this.overrides = overrides;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getUpdated() {
        return updated;
    }

    public void setUpdated(Date updated) {
        this.updated = updated;
    }
}
