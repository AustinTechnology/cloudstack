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
package org.apache.cloudstack.halopsa.assets.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One line of the assets sync plan. */
public class HaloAssetPlanResponse extends BaseResponse {
    @SerializedName("action")
    @Param(description = "create, update, inactivate, no_change, skip_internal, skip_unmapped, conflict, orphaned or deferred")
    private String action;

    @SerializedName("resourcetype")
    @Param(description = "CloudStack resource type")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "CloudStack resource uuid")
    private String resourceId;

    @SerializedName("resourcename")
    @Param(description = "Name")
    private String resourceName;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("halositeid")
    @Param(description = "Halo site id")
    private Long haloSiteId;

    @SerializedName("haloassetid")
    @Param(description = "Halo asset id")
    private Long haloAssetId;

    @SerializedName("serviceclass")
    @Param(description = "Mapping service class")
    private String serviceClass;

    @SerializedName("reason")
    @Param(description = "Why")
    private String reason;

    @SerializedName("blocked")
    @Param(description = "Set when it cannot be applied yet")
    private String blocked;

    @SerializedName("payload")
    @Param(description = "Halo request body")
    private String payload;

    @SerializedName("outboxstate")
    @Param(description = "Outbox state after apply")
    private String outboxState;

    @SerializedName("outboxid")
    @Param(description = "Outbox row")
    private Long outboxId;

    @SerializedName("outcome")
    @Param(description = "What happened on apply")
    private String outcome;

    public HaloAssetPlanResponse() {
        setObjectName("haloassetplan");
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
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

    public String getResourceName() {
        return resourceName;
    }

    public void setResourceName(String resourceName) {
        this.resourceName = resourceName;
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(Long haloClientId) {
        this.haloClientId = haloClientId;
    }

    public Long getHaloSiteId() {
        return haloSiteId;
    }

    public void setHaloSiteId(Long haloSiteId) {
        this.haloSiteId = haloSiteId;
    }

    public Long getHaloAssetId() {
        return haloAssetId;
    }

    public void setHaloAssetId(Long haloAssetId) {
        this.haloAssetId = haloAssetId;
    }

    public String getServiceClass() {
        return serviceClass;
    }

    public void setServiceClass(String serviceClass) {
        this.serviceClass = serviceClass;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getBlocked() {
        return blocked;
    }

    public void setBlocked(String blocked) {
        this.blocked = blocked;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public String getOutboxState() {
        return outboxState;
    }

    public void setOutboxState(String outboxState) {
        this.outboxState = outboxState;
    }

    public Long getOutboxId() {
        return outboxId;
    }

    public void setOutboxId(Long outboxId) {
        this.outboxId = outboxId;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }
}
