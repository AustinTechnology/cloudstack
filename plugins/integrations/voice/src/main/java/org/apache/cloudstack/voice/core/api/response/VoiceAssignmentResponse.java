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
package org.apache.cloudstack.voice.core.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A dated subject to domain assignment */
public class VoiceAssignmentResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the assignment")
    private String id;

    @SerializedName("subjecttype")
    @Param(description = "trunk, did, dialplan, callflow, ipnd_location or pbx")
    private String subjectType;

    @SerializedName("subjectkey")
    @Param(description = "Carrier key: SIP user, E.164 number or range pattern (6186170507#), dialplan id, PBX uuid")
    private String subjectKey;

    @SerializedName("providerid")
    @Param(description = "Provider ID, if the subject is provider specific")
    private String providerId;

    @SerializedName("shared")
    @Param(description = "Shared trunk: outbound calls are attributed by the calling number")
    private Boolean shared;

    @SerializedName("domainid")
    @Param(description = "ID of the domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the domain")
    private String domainName;

    @SerializedName("validfrom")
    @Param(description = "Start (UTC)")
    private Date validFrom;

    @SerializedName("validto")
    @Param(description = "End (UTC), empty while open")
    private Date validTo;

    @SerializedName("voided")
    @Param(description = "Voided at")
    private Date voided;

    @SerializedName("voidreason")
    @Param(description = "Why it was voided")
    private String voidReason;

    public VoiceAssignmentResponse() {
        setObjectName("voiceassignment");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setSubjectType(String v) {
        this.subjectType = v;
    }

    public void setSubjectKey(String v) {
        this.subjectKey = v;
    }

    public void setProviderId(String v) {
        this.providerId = v;
    }

    public void setShared(Boolean v) {
        this.shared = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setValidFrom(Date v) {
        this.validFrom = v;
    }

    public void setValidTo(Date v) {
        this.validTo = v;
    }

    public void setVoided(Date v) {
        this.voided = v;
    }

    public void setVoidReason(String v) {
        this.voidReason = v;
    }
}
