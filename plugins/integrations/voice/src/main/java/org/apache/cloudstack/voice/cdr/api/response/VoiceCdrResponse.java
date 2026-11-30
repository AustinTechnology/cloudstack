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

/** One call record as shown on the Usage page. Fields marked admin are empty for customers. */
public class VoiceCdrResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Record ID")
    private String id;

    @SerializedName("starttime")
    @Param(description = "Call start (UTC; the UI shows AWST)")
    private Date startTime;

    @SerializedName("direction")
    @Param(description = "inbound or outbound")
    private String direction;

    @SerializedName("state")
    @Param(description = "ANSWERED or UNANSWERED")
    private String state;

    @SerializedName("duration")
    @Param(description = "Connected seconds")
    private Integer duration;

    @SerializedName("source")
    @Param(description = "Calling number")
    private String source;

    @SerializedName("destination")
    @Param(description = "Called number")
    private String destination;

    @SerializedName("category")
    @Param(description = "Rate category")
    private String category;

    @SerializedName("trunk")
    @Param(description = "Trunk (SIP user)")
    private String trunk;

    @SerializedName("trunkalias")
    @Param(description = "Trunk alias")
    private String trunkAlias;

    @SerializedName("did")
    @Param(description = "Number the call belongs to")
    private String did;

    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("chargeex")
    @Param(description = "Charge to the customer, ex GST")
    private String chargeEx;

    @SerializedName("included")
    @Param(description = "Covered by the trunk plan (unlimited or allowance)")
    private Boolean included;

    @SerializedName("billed")
    @Param(description = "Already on an applied Halo run")
    private Boolean billed;

    @SerializedName("rateplan")
    @Param(description = "OTW rate plan (admin)")
    private String ratePlan;

    @SerializedName("costex")
    @Param(description = "OTW cost, ex GST (admin)")
    private String costEx;

    @SerializedName("attribution")
    @Param(description = "How the call was attributed (admin)")
    private String attribution;

    @SerializedName("origin")
    @Param(description = "export, uninvoiced or invoice (admin)")
    private String origin;

    @SerializedName("invoicenumber")
    @Param(description = "OTW invoice that listed the call (admin)")
    private String invoiceNumber;

    @SerializedName("rateerror")
    @Param(description = "Why the call is not billable yet (admin)")
    private String rateError;

    @SerializedName("exception")
    @Param(description = "price_changed when OTW changed the price of a billed call (admin)")
    private String exception;

    public VoiceCdrResponse() {
        setObjectName("voicecdr");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setStartTime(Date v) {
        this.startTime = v;
    }

    public void setDirection(String v) {
        this.direction = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setDuration(Integer v) {
        this.duration = v;
    }

    public void setSource(String v) {
        this.source = v;
    }

    public void setDestination(String v) {
        this.destination = v;
    }

    public void setCategory(String v) {
        this.category = v;
    }

    public void setTrunk(String v) {
        this.trunk = v;
    }

    public void setTrunkAlias(String v) {
        this.trunkAlias = v;
    }

    public void setDid(String v) {
        this.did = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setChargeEx(String v) {
        this.chargeEx = v;
    }

    public void setIncluded(Boolean v) {
        this.included = v;
    }

    public void setBilled(Boolean v) {
        this.billed = v;
    }

    public void setRatePlan(String v) {
        this.ratePlan = v;
    }

    public void setCostEx(String v) {
        this.costEx = v;
    }

    public void setAttribution(String v) {
        this.attribution = v;
    }

    public void setOrigin(String v) {
        this.origin = v;
    }

    public void setInvoiceNumber(String v) {
        this.invoiceNumber = v;
    }

    public void setRateError(String v) {
        this.rateError = v;
    }

    public void setException(String v) {
        this.exception = v;
    }
}
