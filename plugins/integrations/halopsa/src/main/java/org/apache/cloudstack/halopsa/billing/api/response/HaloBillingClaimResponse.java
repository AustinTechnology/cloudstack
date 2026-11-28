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

public class HaloBillingClaimResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Id of the claim")
    private String id;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("haloclientname")
    @Param(description = "Halo client name")
    private String haloClientName;

    @SerializedName("halorecurringinvoiceid")
    @Param(description = "Halo recurring invoice id")
    private Long haloRecurringInvoiceId;

    @SerializedName("halolineid")
    @Param(description = "Halo recurring invoice line id")
    private Long haloLineId;

    @SerializedName("haloitemid")
    @Param(description = "Halo item id")
    private Long haloItemId;

    @SerializedName("skumapid")
    @Param(description = "SKU map id")
    private String skuMapId;

    @SerializedName("skuname")
    @Param(description = "SKU name")
    private String skuName;

    @SerializedName("claimed")
    @Param(description = "When claimed")
    private Date claimed;

    @SerializedName("released")
    @Param(description = "When released")
    private Date released;

    public HaloBillingClaimResponse() {
        setObjectName("haloclaim");
    }

    public String getId() {
        return id;
    }

    public void setId(String v) {
        this.id = v;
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

    public Long getHaloRecurringInvoiceId() {
        return haloRecurringInvoiceId;
    }

    public void setHaloRecurringInvoiceId(Long v) {
        this.haloRecurringInvoiceId = v;
    }

    public Long getHaloLineId() {
        return haloLineId;
    }

    public void setHaloLineId(Long v) {
        this.haloLineId = v;
    }

    public Long getHaloItemId() {
        return haloItemId;
    }

    public void setHaloItemId(Long v) {
        this.haloItemId = v;
    }

    public String getSkuMapId() {
        return skuMapId;
    }

    public void setSkuMapId(String v) {
        this.skuMapId = v;
    }

    public String getSkuName() {
        return skuName;
    }

    public void setSkuName(String v) {
        this.skuName = v;
    }

    public Date getClaimed() {
        return claimed;
    }

    public void setClaimed(Date v) {
        this.claimed = v;
    }

    public Date getReleased() {
        return released;
    }

    public void setReleased(Date v) {
        this.released = v;
    }
}
