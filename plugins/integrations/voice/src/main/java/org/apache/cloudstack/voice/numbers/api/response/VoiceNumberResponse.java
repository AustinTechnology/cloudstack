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

/** A numbers-lane voicenumber. */
public class VoiceNumberResponse extends VoiceWriteResponse {
    @SerializedName("id")
    @Param(description = "ID of the number")
    private String id;

    @SerializedName("number")
    @Param(description = "E.164 number or range pattern")
    private String number;

    @SerializedName("kind")
    @Param(description = "geographic, 13, 1300, 1800, mobile or other")
    private String kind;

    @SerializedName("rangesize")
    @Param(description = "Numbers in the range")
    private Integer rangesize;

    @SerializedName("alias")
    @Param(description = "Alias")
    private String alias;

    @SerializedName("status")
    @Param(description = "Carrier status")
    private String status;

    @SerializedName("firstdestination")
    @Param(description = "First destination as the carrier shows it")
    private String firstdestination;

    @SerializedName("destinationname")
    @Param(description = "Name of the dialplan when the first destination is DIALPLAN/<id>")
    private String destinationname;

    @SerializedName("destinationdialplanid")
    @Param(description = "ID of that dialplan in Voice (links to the dialplan page)")
    private String destinationdialplanid;

    @SerializedName("destinations")
    @Param(description = "JSON list of destinations (the destination editor shape)")
    private String destinations;

    @SerializedName("destinationsread")
    @Param(description = "When the destinations were last read from the carrier")
    private Date destinationsread;

    @SerializedName("ipndlocationid")
    @Param(description = "ID of the emergency location")
    private String ipndlocationid;

    @SerializedName("ipndname")
    @Param(description = "Name of the emergency location")
    private String ipndname;

    @SerializedName("ipndaddress")
    @Param(description = "Address of the emergency location")
    private String ipndaddress;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainid;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("ratingtrunk")
    @Param(description = "SIP user of the trunk that rates inbound calls")
    private String ratingtrunk;

    @SerializedName("unrouted")
    @Param(description = "A new number that still has the carrier's default alias api")
    private Boolean unrouted;

    @SerializedName("canroute")
    @Param(description = "The caller may change routing and alias")
    private Boolean canroute;

    @SerializedName("canipnd")
    @Param(description = "The caller may change the emergency location")
    private Boolean canipnd;

    @SerializedName("allowedcountries")
    @Param(description = "PSTN forwarding whitelist, comma separated ISO codes")
    private String allowedcountries;

    @SerializedName("allowedclasses")
    @Param(description = "Destination classes the caller may use, comma separated")
    private String allowedclasses;

    @SerializedName("freeform")
    @Param(description = "The caller may type free-form SIP URIs")
    private Boolean freeform;

    public VoiceNumberResponse() {
        setObjectName("voicenumber");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setNumber(String v) {
        this.number = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setRangesize(Integer v) {
        this.rangesize = v;
    }

    public void setAlias(String v) {
        this.alias = v;
    }

    public void setStatus(String v) {
        this.status = v;
    }

    public void setFirstdestination(String v) {
        this.firstdestination = v;
    }

    public void setDestinationname(String v) {
        this.destinationname = v;
    }

    public void setDestinationdialplanid(String v) {
        this.destinationdialplanid = v;
    }

    public void setDestinations(String v) {
        this.destinations = v;
    }

    public void setDestinationsread(Date v) {
        this.destinationsread = v;
    }

    public void setIpndlocationid(String v) {
        this.ipndlocationid = v;
    }

    public void setIpndname(String v) {
        this.ipndname = v;
    }

    public void setIpndaddress(String v) {
        this.ipndaddress = v;
    }

    public void setDomainid(String v) {
        this.domainid = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setRatingtrunk(String v) {
        this.ratingtrunk = v;
    }

    public void setUnrouted(Boolean v) {
        this.unrouted = v;
    }

    public void setCanroute(Boolean v) {
        this.canroute = v;
    }

    public void setCanipnd(Boolean v) {
        this.canipnd = v;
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
