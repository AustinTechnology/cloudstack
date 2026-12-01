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

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** Usage of one AWST day for a domain or a trunk and category */
public class VoiceUsageResponse extends BaseResponse {
    @SerializedName("day")
    @Param(description = "AWST day, yyyy-MM-dd")
    private String day;

    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("subjecttype")
    @Param(description = "domain or trunk")
    private String subjectType;

    @SerializedName("trunk")
    @Param(description = "Trunk (SIP user) for trunk rows")
    private String trunk;

    @SerializedName("category")
    @Param(description = "Rate category")
    private String category;

    @SerializedName("calls")
    @Param(description = "Answered calls")
    private Long calls;

    @SerializedName("seconds")
    @Param(description = "Connected seconds")
    private Long seconds;

    @SerializedName("chargeex")
    @Param(description = "Charge, ex GST")
    private String chargeEx;

    @SerializedName("costex")
    @Param(description = "OTW cost, ex GST (admin)")
    private String costEx;

    public VoiceUsageResponse() {
        setObjectName("voiceusage");
    }

    public void setDay(String v) {
        this.day = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setSubjectType(String v) {
        this.subjectType = v;
    }

    public void setTrunk(String v) {
        this.trunk = v;
    }

    public void setCategory(String v) {
        this.category = v;
    }

    public void setCalls(Long v) {
        this.calls = v;
    }

    public void setSeconds(Long v) {
        this.seconds = v;
    }

    public void setChargeEx(String v) {
        this.chargeEx = v;
    }

    public void setCostEx(String v) {
        this.costEx = v;
    }
}
