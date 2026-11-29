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

/** The Halo asset type of a CloudStack resource type. */
public class HaloAssetTypeMapResponse extends BaseResponse {
    @SerializedName("resourcetype")
    @Param(description = "CloudStack resource type")
    private String resourceType;

    @SerializedName("assettypeid")
    @Param(description = "Halo asset type id")
    private Long assetTypeId;

    @SerializedName("keyfieldid")
    @Param(description = "Halo field holding the CloudStack uuid")
    private Long keyFieldId;

    @SerializedName("fieldmap")
    @Param(description = "JSON object: CloudStack attribute to Halo field id")
    private String fieldMap;

    @SerializedName("inactivestatusid")
    @Param(description = "Halo status for inactive assets")
    private Long inactiveStatusId;

    @SerializedName("enabled")
    @Param(description = "Sync enabled")
    private boolean enabled;

    @SerializedName("configured")
    @Param(description = "Enabled and the type id is set")
    private boolean configured;

    public HaloAssetTypeMapResponse() {
        setObjectName("haloassettypemap");
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String resourceType) {
        this.resourceType = resourceType;
    }

    public Long getAssetTypeId() {
        return assetTypeId;
    }

    public void setAssetTypeId(Long assetTypeId) {
        this.assetTypeId = assetTypeId;
    }

    public Long getKeyFieldId() {
        return keyFieldId;
    }

    public void setKeyFieldId(Long keyFieldId) {
        this.keyFieldId = keyFieldId;
    }

    public String getFieldMap() {
        return fieldMap;
    }

    public void setFieldMap(String fieldMap) {
        this.fieldMap = fieldMap;
    }

    public Long getInactiveStatusId() {
        return inactiveStatusId;
    }

    public void setInactiveStatusId(Long inactiveStatusId) {
        this.inactiveStatusId = inactiveStatusId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isConfigured() {
        return configured;
    }

    public void setConfigured(boolean configured) {
        this.configured = configured;
    }
}
