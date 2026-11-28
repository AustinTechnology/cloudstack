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

public class HaloBillingQuantityResponse extends BaseResponse {
    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("haloclientname")
    @Param(description = "Halo client name")
    private String haloClientName;

    @SerializedName("skuname")
    @Param(description = "SKU name")
    private String skuName;

    @SerializedName("haloitemid")
    @Param(description = "Halo item id")
    private Long haloItemId;

    @SerializedName("model")
    @Param(description = "subscription or metered")
    private String model;

    @SerializedName("quantity")
    @Param(description = "Proposed quantity")
    private String quantity;

    @SerializedName("runid")
    @Param(description = "Run id")
    private String runId;

    @SerializedName("period")
    @Param(description = "Period")
    private String period;

    public HaloBillingQuantityResponse() {
        setObjectName("halobillingquantity");
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(Long v) {
        this.haloClientId = v;
    }

    public String getHaloClientName() {
        return haloClientName;
    }

    public void setHaloClientName(String v) {
        this.haloClientName = v;
    }

    public String getSkuName() {
        return skuName;
    }

    public void setSkuName(String v) {
        this.skuName = v;
    }

    public Long getHaloItemId() {
        return haloItemId;
    }

    public void setHaloItemId(Long v) {
        this.haloItemId = v;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String v) {
        this.model = v;
    }

    public String getQuantity() {
        return quantity;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String v) {
        this.runId = v;
    }

    public String getPeriod() {
        return period;
    }

    public void setPeriod(String v) {
        this.period = v;
    }
}
