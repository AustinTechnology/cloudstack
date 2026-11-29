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
package org.apache.cloudstack.voice.rating.api.response;

import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Set;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A Voice offering (rate card) */
public class VoiceOfferingResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the offering")
    public String id;

    @SerializedName("name")
    @Param(description = "Name")
    public String name;

    @SerializedName("displaytext")
    @Param(description = "Display text")
    public String displayText;

    @SerializedName("trunktype")
    @Param(description = "sip, teams_dr or teams_oc")
    public String trunkType;

    @SerializedName("plantype")
    @Param(description = "payg, unlimited or allowance")
    public String planType;

    @SerializedName("plancategories")
    @Param(description = "Categories the call plan covers, comma separated")
    public String planCategories;

    @SerializedName("allowanceminutes")
    @Param(description = "Minutes per trunk per Halo period (allowance plans)")
    public Integer allowanceMinutes;

    @SerializedName("state")
    @Param(description = "active or inactive")
    public String state;

    @SerializedName("used")
    @Param(description = "True once a trunk has referenced the offering: its rates are then read-only")
    public Boolean used;

    @SerializedName("trunks")
    @Param(description = "Trunks on this offering now")
    public Long trunks;

    @SerializedName("created")
    @Param(description = "When it was created")
    public Date created;

    @SerializedName("domains")
    @Param(description = "Domain restriction (none = public). Root Admin only", responseObject = VoiceOfferingDomainResponse.class)
    public Set<VoiceOfferingDomainResponse> domains = new LinkedHashSet<>();

    @SerializedName("rates")
    @Param(description = "The rate card, one row per category", responseObject = VoiceOfferingRateResponse.class)
    public Set<VoiceOfferingRateResponse> rates = new LinkedHashSet<>();

    @SerializedName("didprices")
    @Param(description = "DID prices", responseObject = VoiceOfferingDidPriceResponse.class)
    public Set<VoiceOfferingDidPriceResponse> didPrices = new LinkedHashSet<>();

    public VoiceOfferingResponse() {
        setObjectName("voiceoffering");
    }
}
