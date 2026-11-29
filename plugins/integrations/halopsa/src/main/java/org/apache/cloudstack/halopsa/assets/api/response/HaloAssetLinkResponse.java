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

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One HaloPSA asset link. */
public class HaloAssetLinkResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Link id")
    private String id;

    @SerializedName("resourcetype")
    @Param(description = "CloudStack resource type")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "CloudStack resource uuid")
    private String resourceId;

    @SerializedName("resourcename")
    @Param(description = "CloudStack resource name")
    private String resourceName;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("halositeid")
    @Param(description = "Halo site id")
    private Long haloSiteId;

    @SerializedName("haloassetid")
    @Param(description = "Halo asset id, empty until created or verified")
    private Long haloAssetId;

    @SerializedName("state")
    @Param(description = "pending, active, inactive, conflict or orphaned")
    private String state;

    @SerializedName("dirty")
    @Param(description = "Marked for the next sync")
    private boolean dirty;

    @SerializedName("dirtyreason")
    @Param(description = "Why it was marked")
    private String dirtyReason;

    @SerializedName("lastsynced")
    @Param(description = "Last verified write")
    private Date lastSynced;

    @SerializedName("lasterror")
    @Param(description = "Last error")
    private String lastError;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    @SerializedName("deactivated")
    @Param(description = "Inactivated")
    private Date deactivated;

    public HaloAssetLinkResponse() {
        setObjectName("haloassetlink");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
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

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    public String getDirtyReason() {
        return dirtyReason;
    }

    public void setDirtyReason(String dirtyReason) {
        this.dirtyReason = dirtyReason;
    }

    public Date getLastSynced() {
        return lastSynced;
    }

    public void setLastSynced(Date lastSynced) {
        this.lastSynced = lastSynced;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getDeactivated() {
        return deactivated;
    }

    public void setDeactivated(Date deactivated) {
        this.deactivated = deactivated;
    }
}
