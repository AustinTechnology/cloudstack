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
package org.apache.cloudstack.voice.numbers.api.response;



import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A numbers-lane voicedialplan. */
public class VoiceDialplanResponse extends VoiceWriteResponse {
    @SerializedName("id")
    @Param(description = "ID of the dialplan")
    private String id;

    @SerializedName("carrierid")
    @Param(description = "The carrier's dialplan id")
    private String carrierid;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("active")
    @Param(description = "Active")
    private Boolean active;

    @SerializedName("destinations")
    @Param(description = "JSON list of destinations")
    private String destinations;

    @SerializedName("destinationseditable")
    @Param(description = "False when the dialplan uses destination types only the portal can edit")
    private Boolean destinationseditable;

    @SerializedName("numbers")
    @Param(description = "Numbers whose first destination is this dialplan, comma separated")
    private String numbers;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainid;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("canedit")
    @Param(description = "The caller may edit")
    private Boolean canedit;

    @SerializedName("allowedcountries")
    @Param(description = "PSTN forwarding whitelist")
    private String allowedcountries;

    @SerializedName("allowedclasses")
    @Param(description = "Destination classes the caller may use")
    private String allowedclasses;

    @SerializedName("freeform")
    @Param(description = "The caller may type free-form SIP URIs")
    private Boolean freeform;

    public VoiceDialplanResponse() {
        setObjectName("voicedialplan");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setCarrierid(String v) {
        this.carrierid = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setActive(Boolean v) {
        this.active = v;
    }

    public void setDestinations(String v) {
        this.destinations = v;
    }

    public void setDestinationseditable(Boolean v) {
        this.destinationseditable = v;
    }

    public void setNumbers(String v) {
        this.numbers = v;
    }

    public void setDomainid(String v) {
        this.domainid = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setCanedit(Boolean v) {
        this.canedit = v;
    }

    public void setAllowedcountries(String v) {
        this.allowedcountries = v;
    }

    public void setAllowedclasses(String v) {
        this.allowedclasses = v;
    }

    public void setFreeform(Boolean v) {
        this.freeform = v;
    }
}
