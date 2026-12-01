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

public class HaloBillingLineResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Id of the line")
    private String id;

    @SerializedName("runid")
    @Param(description = "Run id")
    private String runId;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("haloclientname")
    @Param(description = "Halo client name")
    private String haloClientName;

    @SerializedName("claimid")
    @Param(description = "Claim id")
    private String claimId;

    @SerializedName("halorecurringinvoiceid")
    @Param(description = "Halo recurring invoice id")
    private Long haloRecurringInvoiceId;

    @SerializedName("halolineid")
    @Param(description = "Halo line id")
    private Long haloLineId;

    @SerializedName("haloitemid")
    @Param(description = "Halo item id")
    private Long haloItemId;

    @SerializedName("skuname")
    @Param(description = "SKU name")
    private String skuName;

    @SerializedName("linekind")
    @Param(description = "quantity, metered, adjustment or correction")
    private String lineKind;

    @SerializedName("rawqty")
    @Param(description = "Computed quantity before rounding")
    private String rawQty;

    @SerializedName("haloqty")
    @Param(description = "Halo quantity at preview")
    private String haloQty;

    @SerializedName("lastwrittenqty")
    @Param(description = "Quantity this plugin last wrote")
    private String lastWrittenQty;

    @SerializedName("proposedqty")
    @Param(description = "Proposed quantity (adjustment or correction: signed difference)")
    private String proposedQty;

    @SerializedName("difference")
    @Param(description = "Proposed minus current")
    private String difference;

    @SerializedName("unitprice")
    @Param(description = "Unit price seen on the Halo line (display only)")
    private String unitPrice;

    @SerializedName("proposedunitprice")
    @Param(description = "PRICED lines: the unit price the source proposes (ex GST); the Halo line's price after apply")
    private String proposedUnitPrice;

    @SerializedName("description")
    @Param(description = "PRICED lines: the description proposed for the Halo line")
    private String description;

    @SerializedName("source")
    @Param(description = "PRICED lines: the external meter source")
    private String source;

    @SerializedName("estimatedvalue")
    @Param(description = "Proposed quantity times the price seen (display only)")
    private String estimatedValue;

    @SerializedName("nextcreation")
    @Param(description = "When the recurring invoice next generates")
    private Date nextCreation;

    @SerializedName("state")
    @Param(description = "Line state")
    private String state;

    @SerializedName("outboxid")
    @Param(description = "Outbox row")
    private Long outboxId;

    @SerializedName("note")
    @Param(description = "Note")
    private String note;

    public HaloBillingLineResponse() {
        setObjectName("halobillingline");
    }

    public String getId() {
        return id;
    }

    public void setId(String v) {
        this.id = v;
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String v) {
        this.runId = v;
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

    public String getClaimId() {
        return claimId;
    }

    public void setClaimId(String v) {
        this.claimId = v;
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

    public String getSkuName() {
        return skuName;
    }

    public void setSkuName(String v) {
        this.skuName = v;
    }

    public String getLineKind() {
        return lineKind;
    }

    public void setLineKind(String v) {
        this.lineKind = v;
    }

    public String getRawQty() {
        return rawQty;
    }

    public void setRawQty(String v) {
        this.rawQty = v;
    }

    public String getHaloQty() {
        return haloQty;
    }

    public void setHaloQty(String v) {
        this.haloQty = v;
    }

    public String getLastWrittenQty() {
        return lastWrittenQty;
    }

    public void setLastWrittenQty(String v) {
        this.lastWrittenQty = v;
    }

    public String getProposedQty() {
        return proposedQty;
    }

    public void setProposedQty(String v) {
        this.proposedQty = v;
    }

    public String getDifference() {
        return difference;
    }

    public void setDifference(String v) {
        this.difference = v;
    }

    public String getProposedUnitPrice() {
        return proposedUnitPrice;
    }

    public void setProposedUnitPrice(String v) {
        this.proposedUnitPrice = v;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String v) {
        this.source = v;
    }

    public String getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(String v) {
        this.unitPrice = v;
    }

    public String getEstimatedValue() {
        return estimatedValue;
    }

    public void setEstimatedValue(String v) {
        this.estimatedValue = v;
    }

    public Date getNextCreation() {
        return nextCreation;
    }

    public void setNextCreation(Date v) {
        this.nextCreation = v;
    }

    public String getState() {
        return state;
    }

    public void setState(String v) {
        this.state = v;
    }

    public Long getOutboxId() {
        return outboxId;
    }

    public void setOutboxId(Long v) {
        this.outboxId = v;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String v) {
        this.note = v;
    }
}
