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
import java.util.List;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

public class HaloTicketResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Halo ticket id")
    private Long id;

    @SerializedName("summary")
    @Param(description = "Summary")
    private String summary;

    @SerializedName("details")
    @Param(description = "Details as plain text (detail view only)")
    private String details;

    @SerializedName("status")
    @Param(description = "Status")
    private String status;

    @SerializedName("statusid")
    @Param(description = "Status id")
    private Long statusId;

    @SerializedName("open")
    @Param(description = "Not closed")
    private Boolean open;

    @SerializedName("tickettypeid")
    @Param(description = "Ticket type id")
    private Long ticketTypeId;

    @SerializedName("tickettype")
    @Param(description = "Ticket type")
    private String ticketType;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("created")
    @Param(description = "Opened")
    private Date created;

    @SerializedName("lastupdate")
    @Param(description = "Last update")
    private Date lastUpdate;

    @SerializedName("resourceid")
    @Param(description = "Linked virtual machine")
    private String resourceId;

    @SerializedName("origin")
    @Param(description = "alert, portal, order, plugin or manual when CloudStack raised it")
    private String origin;

    @SerializedName("action")
    @Param(description = "Visible actions (detail view only)")
    private List<HaloTicketActionResponse> actions;

    public HaloTicketResponse() {
        setObjectName("haloticket");
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getDetails() {
        return details;
    }

    public void setDetails(String details) {
        this.details = details;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getStatusId() {
        return statusId;
    }

    public void setStatusId(Long statusId) {
        this.statusId = statusId;
    }

    public Boolean getOpen() {
        return open;
    }

    public void setOpen(Boolean open) {
        this.open = open;
    }

    public Long getTicketTypeId() {
        return ticketTypeId;
    }

    public void setTicketTypeId(Long ticketTypeId) {
        this.ticketTypeId = ticketTypeId;
    }

    public String getTicketType() {
        return ticketType;
    }

    public void setTicketType(String ticketType) {
        this.ticketType = ticketType;
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(Long haloClientId) {
        this.haloClientId = haloClientId;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getLastUpdate() {
        return lastUpdate;
    }

    public void setLastUpdate(Date lastUpdate) {
        this.lastUpdate = lastUpdate;
    }

    public String getResourceId() {
        return resourceId;
    }

    public void setResourceId(String resourceId) {
        this.resourceId = resourceId;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public List<HaloTicketActionResponse> getActions() {
        return actions;
    }

    public void setActions(List<HaloTicketActionResponse> actions) {
        this.actions = actions;
    }
}
