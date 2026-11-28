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

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

public class HaloAlertRuleResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Rule id")
    private String id;

    @SerializedName("name")
    @Param(description = "Rule name")
    private String name;

    @SerializedName("priorityorder")
    @Param(description = "Evaluation order, lowest first; the first matching enabled rule wins")
    private Integer priorityOrder;

    @SerializedName("source")
    @Param(description = "alert, event, vm_state or plugin")
    private String source;

    @SerializedName("matchjson")
    @Param(description = "Match document")
    private String matchJson;

    @SerializedName("clientresolution")
    @Param(description = "resource, domain or internal")
    private String clientResolution;

    @SerializedName("tickettypeid")
    @Param(description = "Halo ticket type id")
    private Integer ticketTypeId;

    @SerializedName("slaid")
    @Param(description = "Halo SLA id")
    private Integer slaId;

    @SerializedName("priorityid")
    @Param(description = "Halo priority id (local to the SLA)")
    private Integer priorityId;

    @SerializedName("team")
    @Param(description = "Halo team")
    private String team;

    @SerializedName("customervisible")
    @Param(description = "Visible to the customer in the portal")
    private Boolean customerVisible;

    @SerializedName("recoveryjson")
    @Param(description = "Recovery document")
    private String recoveryJson;

    @SerializedName("autoresolve")
    @Param(description = "Resolve the ticket on recovery when nobody has worked on it")
    private Boolean autoResolve;

    @SerializedName("resolvestatusid")
    @Param(description = "Halo status id used to resolve")
    private Integer resolveStatusId;

    @SerializedName("correlatewindow")
    @Param(description = "Seconds an open ticket absorbs repeats")
    private Integer correlateWindow;

    @SerializedName("reoccurnoteinterval")
    @Param(description = "Minimum seconds between re-occurrence notes")
    private Integer reoccurNoteInterval;

    @SerializedName("enabled")
    @Param(description = "Whether the rule is evaluated")
    private Boolean enabled;

    @SerializedName("note")
    @Param(description = "Admin note")
    private String note;

    @SerializedName("compileerror")
    @Param(description = "Set when the stored match document no longer compiles")
    private String compileError;

    public HaloAlertRuleResponse() {
        setObjectName("haloalertrule");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getPriorityOrder() {
        return priorityOrder;
    }

    public void setPriorityOrder(Integer priorityOrder) {
        this.priorityOrder = priorityOrder;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getMatchJson() {
        return matchJson;
    }

    public void setMatchJson(String matchJson) {
        this.matchJson = matchJson;
    }

    public String getClientResolution() {
        return clientResolution;
    }

    public void setClientResolution(String clientResolution) {
        this.clientResolution = clientResolution;
    }

    public Integer getTicketTypeId() {
        return ticketTypeId;
    }

    public void setTicketTypeId(Integer ticketTypeId) {
        this.ticketTypeId = ticketTypeId;
    }

    public Integer getSlaId() {
        return slaId;
    }

    public void setSlaId(Integer slaId) {
        this.slaId = slaId;
    }

    public Integer getPriorityId() {
        return priorityId;
    }

    public void setPriorityId(Integer priorityId) {
        this.priorityId = priorityId;
    }

    public String getTeam() {
        return team;
    }

    public void setTeam(String team) {
        this.team = team;
    }

    public Boolean getCustomerVisible() {
        return customerVisible;
    }

    public void setCustomerVisible(Boolean customerVisible) {
        this.customerVisible = customerVisible;
    }

    public String getRecoveryJson() {
        return recoveryJson;
    }

    public void setRecoveryJson(String recoveryJson) {
        this.recoveryJson = recoveryJson;
    }

    public Boolean getAutoResolve() {
        return autoResolve;
    }

    public void setAutoResolve(Boolean autoResolve) {
        this.autoResolve = autoResolve;
    }

    public Integer getResolveStatusId() {
        return resolveStatusId;
    }

    public void setResolveStatusId(Integer resolveStatusId) {
        this.resolveStatusId = resolveStatusId;
    }

    public Integer getCorrelateWindow() {
        return correlateWindow;
    }

    public void setCorrelateWindow(Integer correlateWindow) {
        this.correlateWindow = correlateWindow;
    }

    public Integer getReoccurNoteInterval() {
        return reoccurNoteInterval;
    }

    public void setReoccurNoteInterval(Integer reoccurNoteInterval) {
        this.reoccurNoteInterval = reoccurNoteInterval;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getCompileError() {
        return compileError;
    }

    public void setCompileError(String compileError) {
        this.compileError = compileError;
    }
}
