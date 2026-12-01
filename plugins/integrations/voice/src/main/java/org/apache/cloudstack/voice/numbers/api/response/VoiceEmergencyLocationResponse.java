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

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A numbers-lane voiceemergencylocation (DESIGN 21.4): the address and contact are customer data, shown to admins and the owner only. */
public class VoiceEmergencyLocationResponse extends VoiceWriteResponse {
    @SerializedName("id")
    @Param(description = "ID of the location")
    private String id;

    @SerializedName("carrierid")
    @Param(description = "The carrier's location id")
    private String carrierid;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("address")
    @Param(description = "Formatted address")
    private String address;

    @SerializedName("missingfields")
    @Param(description = "Missing mandatory IPND fields")
    private String missingfields;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainid;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("locid")
    @Param(description = "nbn LocID (CloudStack only; never sent to the carrier)")
    private String locid;

    @SerializedName("locsource")
    @Param(description = "Where the LocID came from: carbon, manual or import")
    private String locsource;

    @SerializedName("locmatched")
    @Param(description = "When the LocID was set")
    private Date locmatched;

    @SerializedName("addressparts")
    @Param(description = "The structured IPND service address (JSON)")
    private String addressparts;

    @SerializedName("contactname")
    @Param(description = "IPND contact name")
    private String contactname;

    @SerializedName("contactnumber")
    @Param(description = "IPND contact number")
    private String contactnumber;

    @SerializedName("listcode")
    @Param(description = "UL unlisted, LE listed, SA suppressed")
    private String listcode;

    @SerializedName("carrierupdated")
    @Param(description = "When the carrier's IPND record last changed")
    private Date carrierupdated;

    @SerializedName("uploaderrors")
    @Param(description = "IPND Manager rejections the carrier reports")
    private String uploaderrors;

    @SerializedName("numbers")
    @Param(description = "Numbers using the location (comma-separated)")
    private String numbers;

    @SerializedName("numbercount")
    @Param(description = "How many numbers use the location")
    private Integer numbercount;

    @SerializedName("stale")
    @Param(description = "True when the record has not been updated for 6 months (reconcile)")
    private Boolean stale;

    @SerializedName("unused")
    @Param(description = "True when no number uses the location")
    private Boolean unused;

    @SerializedName("shared")
    @Param(description = "True when numbers of several domains use the location")
    private Boolean shared;

    @SerializedName("duplicate")
    @Param(description = "True when another location has the same LocID or address")
    private Boolean duplicate;

    @SerializedName("matchstate")
    @Param(description = "Bulk LocID match: auto, pick or none")
    private String matchstate;

    @SerializedName("matchcandidates")
    @Param(description = "Bulk LocID match candidates (JSON)")
    private String matchcandidates;

    @SerializedName("canedit")
    @Param(description = "True when the caller may replace the location and move numbers to it")
    private Boolean canedit;

    public VoiceEmergencyLocationResponse() {
        setObjectName("voiceemergencylocation");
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

    public void setAddress(String v) {
        this.address = v;
    }

    public void setMissingfields(String v) {
        this.missingfields = v;
    }

    public void setDomainid(String v) {
        this.domainid = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setLocid(String v) {
        this.locid = v;
    }

    public void setLocsource(String v) {
        this.locsource = v;
    }

    public void setLocmatched(Date v) {
        this.locmatched = v;
    }

    public void setAddressparts(String v) {
        this.addressparts = v;
    }

    public void setContactname(String v) {
        this.contactname = v;
    }

    public void setContactnumber(String v) {
        this.contactnumber = v;
    }

    public void setListcode(String v) {
        this.listcode = v;
    }

    public void setCarrierupdated(Date v) {
        this.carrierupdated = v;
    }

    public void setUploaderrors(String v) {
        this.uploaderrors = v;
    }

    public void setNumbers(String v) {
        this.numbers = v;
    }

    public void setNumbercount(Integer v) {
        this.numbercount = v;
    }

    public void setStale(Boolean v) {
        this.stale = v;
    }

    public void setUnused(Boolean v) {
        this.unused = v;
    }

    public void setShared(Boolean v) {
        this.shared = v;
    }

    public void setDuplicate(Boolean v) {
        this.duplicate = v;
    }

    public void setMatchstate(String v) {
        this.matchstate = v;
    }

    public void setMatchcandidates(String v) {
        this.matchcandidates = v;
    }

    public void setCanedit(Boolean v) {
        this.canedit = v;
    }
}
