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
package org.apache.cloudstack.voice.ordering.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A quote or an order for new numbers */
public class VoiceOrderResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the quote or order")
    private String id;

    @SerializedName("kind")
    @Param(description = "geographic, 1300 or 1800")
    private String kind;

    @SerializedName("domainid")
    @Param(description = "ID of the domain the numbers are for")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the domain")
    private String domainName;

    @SerializedName("state")
    @Param(description = "quoted, submitted, sent, completed, failed or timedout")
    private String state;

    @SerializedName("suburb")
    @Param(description = "Suburb of a geographic order")
    private String suburb;

    @SerializedName("locationid")
    @Param(description = "Emergency location id")
    private String locationId;

    @SerializedName("locationname")
    @Param(description = "Emergency location name")
    private String locationName;

    @SerializedName("rangesize")
    @Param(description = "1, 10 or 100 numbers")
    private Integer rangeSize;

    @SerializedName("pricepermonth")
    @Param(description = "Monthly price at the carrier, GST inclusive")
    private String pricePerMonth;

    @SerializedName("setupfee")
    @Param(description = "One-off setup fee at the carrier, GST inclusive")
    private String setupFee;

    @SerializedName("quoteexpires")
    @Param(description = "The quote can be ordered until this time")
    private Date quoteExpires;

    @SerializedName("numbers")
    @Param(description = "The numbers the carrier allocated")
    private String numbers;

    @SerializedName("routing")
    @Param(description = "Destinations to apply, JSON")
    private String routing;

    @SerializedName("voicejobid")
    @Param(description = "ID of the order job")
    private String jobId;

    @SerializedName("error")
    @Param(description = "What went wrong, if anything")
    private String error;

    @SerializedName("created")
    @Param(description = "When the quote was made")
    private Date created;

    @SerializedName("message")
    @Param(description = "What this call did, for example a dry run")
    private String message;

    public VoiceOrderResponse() {
        setObjectName("voiceorder");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setSuburb(String v) {
        this.suburb = v;
    }

    public void setLocationId(String v) {
        this.locationId = v;
    }

    public void setLocationName(String v) {
        this.locationName = v;
    }

    public void setRangeSize(Integer v) {
        this.rangeSize = v;
    }

    public void setPricePerMonth(String v) {
        this.pricePerMonth = v;
    }

    public void setSetupFee(String v) {
        this.setupFee = v;
    }

    public void setQuoteExpires(Date v) {
        this.quoteExpires = v;
    }

    public void setNumbers(String v) {
        this.numbers = v;
    }

    public void setRouting(String v) {
        this.routing = v;
    }

    public void setJobId(String v) {
        this.jobId = v;
    }

    public void setError(String v) {
        this.error = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }

    public void setMessage(String v) {
        this.message = v;
    }
}
