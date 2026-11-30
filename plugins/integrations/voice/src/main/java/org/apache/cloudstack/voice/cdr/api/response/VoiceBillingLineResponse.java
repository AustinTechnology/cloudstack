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
package org.apache.cloudstack.voice.cdr.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One line Voice would give HaloPSA for a domain and period, or a true-up part of it */
public class VoiceBillingLineResponse extends BaseResponse {
    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("period")
    @Param(description = "Halo period key, for example halo:2026-12")
    private String period;

    @SerializedName("periodfrom")
    @Param(description = "Period start (UTC)")
    private Date periodFrom;

    @SerializedName("periodto")
    @Param(description = "Period end (UTC)")
    private Date periodTo;

    @SerializedName("kind")
    @Param(description = "calls, trueup or did")
    private String kind;

    @SerializedName("item")
    @Param(description = "Meter key, for example voice.calls or voice.did.fnn")
    private String item;

    @SerializedName("quantity")
    @Param(description = "Quantity")
    private String quantity;

    @SerializedName("unitpriceex")
    @Param(description = "Unit price, ex GST")
    private String unitPriceEx;

    @SerializedName("amountex")
    @Param(description = "Amount, ex GST")
    private String amountEx;

    @SerializedName("description")
    @Param(description = "Description for the Halo line")
    private String description;

    @SerializedName("ready")
    @Param(description = "Whether the period can be billed for this domain now")
    private Boolean ready;

    @SerializedName("reasons")
    @Param(description = "Why it cannot, separated by semicolons")
    private String reasons;

    @SerializedName("state")
    @Param(description = "pending, or applied when a Halo run already used it")
    private String state;

    public VoiceBillingLineResponse() {
        setObjectName("voicebillingline");
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setPeriod(String v) {
        this.period = v;
    }

    public void setPeriodFrom(Date v) {
        this.periodFrom = v;
    }

    public void setPeriodTo(Date v) {
        this.periodTo = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setItem(String v) {
        this.item = v;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public void setUnitPriceEx(String v) {
        this.unitPriceEx = v;
    }

    public void setAmountEx(String v) {
        this.amountEx = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setReady(Boolean v) {
        this.ready = v;
    }

    public void setReasons(String v) {
        this.reasons = v;
    }

    public void setState(String v) {
        this.state = v;
    }
}
