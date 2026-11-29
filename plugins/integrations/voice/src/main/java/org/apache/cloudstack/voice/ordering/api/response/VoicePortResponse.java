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

/** A number port at the carrier, read-only */
public class VoicePortResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the port")
    private String id;

    @SerializedName("carrierportid")
    @Param(description = "The carrier portal id")
    private String carrierPortId;

    @SerializedName("numbers")
    @Param(description = "Ported numbers, as the carrier writes them")
    private String numbers;

    @SerializedName("status")
    @Param(description = "Carrier status, for example Awaiting Upstream or Completed")
    private String status;

    @SerializedName("liststate")
    @Param(description = "active, inactive or completed")
    private String listState;

    @SerializedName("porttype")
    @Param(description = "A, C, 1300, 13xxxx, 1800 or S")
    private String portType;

    @SerializedName("portdate")
    @Param(description = "Scheduled or actual cutover date")
    private String portDate;

    @SerializedName("lastupdated")
    @Param(description = "Last change at the carrier")
    private String lastUpdated;

    @SerializedName("domainid")
    @Param(description = "ID of the domain the port is linked to")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the domain")
    private String domainName;

    @SerializedName("description")
    @Param(description = "The carrier description (administrators only)")
    private String description;

    @SerializedName("losingcarrier")
    @Param(description = "The losing carrier (administrators only)")
    private String losingCarrier;

    @SerializedName("followupdate")
    @Param(description = "Carrier follow-up date (administrators only)")
    private String followupDate;

    @SerializedName("timeline")
    @Param(description = "Status history, JSON; notes for administrators only")
    private String timeline;

    @SerializedName("completionrouting")
    @Param(description = "Routing applied when the port completes, JSON (administrators only)")
    private String completionRouting;

    @SerializedName("completionapplied")
    @Param(description = "When completion routing finished")
    private Date completionApplied;

    @SerializedName("statuschanged")
    @Param(description = "When Voice saw the status change")
    private Date statusChanged;

    public VoicePortResponse() {
        setObjectName("voiceport");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setCarrierPortId(String v) {
        this.carrierPortId = v;
    }

    public void setNumbers(String v) {
        this.numbers = v;
    }

    public void setStatus(String v) {
        this.status = v;
    }

    public void setListState(String v) {
        this.listState = v;
    }

    public void setPortType(String v) {
        this.portType = v;
    }

    public void setPortDate(String v) {
        this.portDate = v;
    }

    public void setLastUpdated(String v) {
        this.lastUpdated = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setLosingCarrier(String v) {
        this.losingCarrier = v;
    }

    public void setFollowupDate(String v) {
        this.followupDate = v;
    }

    public void setTimeline(String v) {
        this.timeline = v;
    }

    public void setCompletionRouting(String v) {
        this.completionRouting = v;
    }

    public void setCompletionApplied(Date v) {
        this.completionApplied = v;
    }

    public void setStatusChanged(Date v) {
        this.statusChanged = v;
    }
}
