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

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloBillingDetailResponse extends BaseResponse {
    @SerializedName("usageday")
    @Param(description = "GMT usage day")
    private String usageDay;

    @SerializedName("mappingid")
    @Param(description = "Mapping row used")
    private Long mappingId;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("resourcetype")
    @Param(description = "Resource type")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "Resource id")
    private String resourceId;

    @SerializedName("resourcename")
    @Param(description = "Resource name")
    private String resourceName;

    @SerializedName("domainid")
    @Param(description = "Domain id")
    private String domainId;

    @SerializedName("skuname")
    @Param(description = "SKU name")
    private String skuName;

    @SerializedName("quantity")
    @Param(description = "Quantity of the day")
    private String quantity;

    @SerializedName("excludedreason")
    @Param(description = "Why the usage is not billed")
    private String excludedReason;

    public HaloBillingDetailResponse() {
        setObjectName("halobillingdetail");
    }

    public String getUsageDay() {
        return usageDay;
    }

    public void setUsageDay(String v) {
        this.usageDay = v;
    }

    public Long getMappingId() {
        return mappingId;
    }

    public void setMappingId(Long v) {
        this.mappingId = v;
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(Long v) {
        this.haloClientId = v;
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String v) {
        this.resourceType = v;
    }

    public String getResourceId() {
        return resourceId;
    }

    public void setResourceId(String v) {
        this.resourceId = v;
    }

    public String getResourceName() {
        return resourceName;
    }

    public void setResourceName(String v) {
        this.resourceName = v;
    }

    public String getDomainId() {
        return domainId;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public String getSkuName() {
        return skuName;
    }

    public void setSkuName(String v) {
        this.skuName = v;
    }

    public String getQuantity() {
        return quantity;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public String getExcludedReason() {
        return excludedReason;
    }

    public void setExcludedReason(String v) {
        this.excludedReason = v;
    }
}
