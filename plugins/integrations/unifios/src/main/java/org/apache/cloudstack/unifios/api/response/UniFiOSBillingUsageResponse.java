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
package org.apache.cloudstack.unifios.api.response;

import java.util.List;

import org.apache.cloudstack.api.BaseResponse;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One billing row for a domain and size, as the meter source would give it to HaloPSA. */
public class UniFiOSBillingUsageResponse extends BaseResponse {
    @SerializedName("periodkey")
    @Param(description = "Billing period key")
    private String periodKey;

    @SerializedName("snapshotkey")
    @Param(description = "Key of the snapshot these rows belong to (what applied() freezes)")
    private String snapshotKey;

    @SerializedName("domainid")
    @Param(description = "ID of the domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the domain")
    private String domain;

    @SerializedName("meterkey")
    @Param(description = "HaloPSA meter, unifios.controller.<size>")
    private String meterKey;

    @SerializedName("quantity")
    @Param(description = "Controller-months, 4 decimals")
    private String quantity;

    @SerializedName("unitpriceex")
    @Param(description = "Price per controller-month, AUD ex GST")
    private String unitPriceEx;

    @SerializedName("amountex")
    @Param(description = "Quantity times unit price, AUD ex GST")
    private String amountEx;

    @SerializedName("description")
    @Param(description = "Line description for HaloPSA")
    private String description;

    @SerializedName("halomapping")
    @Param(description = "mapped, or why HaloPSA will exclude the domain: unmapped, internal, managed-service, not-billable")
    private String haloMapping;

    @SerializedName("excluded")
    @Param(description = "True when HaloPSA will leave this row out (the domain is not mapped to a billable customer)")
    private Boolean excluded;

    @SerializedName("ready")
    @Param(description = "Whether the period can be billed for the domain now")
    private Boolean ready;

    @SerializedName("notreadyreasons")
    @Param(description = "Why not, separated by semicolons")
    private String notReadyReasons;

    public UniFiOSBillingUsageResponse() {
        setObjectName("unifiosbillingusage");
    }

    public static UniFiOSBillingUsageResponse of(String periodKey, String snapshotKey, String domainUuid, String domainName, BillingMeterSource.Row r, String haloMapping,
            boolean excluded, List<String> reasons) {
        UniFiOSBillingUsageResponse x = new UniFiOSBillingUsageResponse();
        x.periodKey = periodKey;
        x.snapshotKey = snapshotKey;
        x.domainId = domainUuid;
        x.domain = domainName;
        x.meterKey = r.meterKey();
        x.quantity = r.quantity().toPlainString();
        x.unitPriceEx = r.unitPriceEx().toPlainString();
        x.amountEx = r.quantity().multiply(r.unitPriceEx()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        x.description = r.description();
        x.haloMapping = haloMapping;
        x.excluded = excluded;
        x.ready = reasons.isEmpty();
        x.notReadyReasons = String.join("; ", reasons);
        return x;
    }

    public String getPeriodKey() {
        return periodKey;
    }

    public String getSnapshotKey() {
        return snapshotKey;
    }

    public String getDomainId() {
        return domainId;
    }

    public String getDomain() {
        return domain;
    }

    public String getMeterKey() {
        return meterKey;
    }

    public String getQuantity() {
        return quantity;
    }

    public String getUnitPriceEx() {
        return unitPriceEx;
    }

    public String getAmountEx() {
        return amountEx;
    }

    public String getDescription() {
        return description;
    }

    public String getHaloMapping() {
        return haloMapping;
    }

    public Boolean getExcluded() {
        return excluded;
    }

    public Boolean getReady() {
        return ready;
    }

    public String getNotReadyReasons() {
        return notReadyReasons;
    }
}
