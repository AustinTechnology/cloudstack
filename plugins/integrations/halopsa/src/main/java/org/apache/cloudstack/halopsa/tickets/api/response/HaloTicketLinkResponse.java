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

public class HaloTicketLinkResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Link id")
    private String id;

    @SerializedName("dedupekey")
    @Param(description = "Dedupe key (also the Halo third_party_id_string)")
    private String dedupeKey;

    @SerializedName("haloticketid")
    @Param(description = "Halo ticket id; empty until the ticket exists in Halo")
    private Long haloTicketId;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("rule")
    @Param(description = "Rule name")
    private String rule;

    @SerializedName("origin")
    @Param(description = "alert, portal, order, plugin or manual")
    private String origin;

    @SerializedName("resourcetype")
    @Param(description = "Resource type")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "Resource id")
    private String resourceId;

    @SerializedName("customervisible")
    @Param(description = "Shown to the customer")
    private Boolean customerVisible;

    @SerializedName("summary")
    @Param(description = "Ticket summary")
    private String summary;

    @SerializedName("state")
    @Param(description = "open, resolved_by_plugin, closed_in_halo or expired")
    private String state;

    @SerializedName("occurrencecount")
    @Param(description = "Signals folded into this ticket")
    private Integer occurrenceCount;

    @SerializedName("firstseen")
    @Param(description = "First signal")
    private Date firstSeen;

    @SerializedName("lastseen")
    @Param(description = "Latest signal")
    private Date lastSeen;

    @SerializedName("resolved")
    @Param(description = "When recovery was seen")
    private Date resolved;

    public HaloTicketLinkResponse() {
        setObjectName("haloticketlink");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public void setDedupeKey(String dedupeKey) {
        this.dedupeKey = dedupeKey;
    }

    public Long getHaloTicketId() {
        return haloTicketId;
    }

    public void setHaloTicketId(Long haloTicketId) {
        this.haloTicketId = haloTicketId;
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(Long haloClientId) {
        this.haloClientId = haloClientId;
    }

    public String getRule() {
        return rule;
    }

    public void setRule(String rule) {
        this.rule = rule;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String resourceType) {
        this.resourceType = resourceType;
    }

    public String getResourceId() {
        return resourceId;
    }

    public void setResourceId(String resourceId) {
        this.resourceId = resourceId;
    }

    public Boolean getCustomerVisible() {
        return customerVisible;
    }

    public void setCustomerVisible(Boolean customerVisible) {
        this.customerVisible = customerVisible;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public Integer getOccurrenceCount() {
        return occurrenceCount;
    }

    public void setOccurrenceCount(Integer occurrenceCount) {
        this.occurrenceCount = occurrenceCount;
    }

    public Date getFirstSeen() {
        return firstSeen;
    }

    public void setFirstSeen(Date firstSeen) {
        this.firstSeen = firstSeen;
    }

    public Date getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(Date lastSeen) {
        this.lastSeen = lastSeen;
    }

    public Date getResolved() {
        return resolved;
    }

    public void setResolved(Date resolved) {
        this.resolved = resolved;
    }
}
