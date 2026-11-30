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

/** A numbers-lane voicetrunk. */
public class VoiceTrunkResponse extends VoiceWriteResponse {
    @SerializedName("id")
    @Param(description = "ID of the trunk")
    private String id;

    @SerializedName("type")
    @Param(description = "sip, teams_dr or teams_oc")
    private String type;

    @SerializedName("carrierid")
    @Param(description = "The carrier's id for the trunk or product")
    private String carrierid;

    @SerializedName("sipuser")
    @Param(description = "SIP user (null for Teams)")
    private String sipuser;

    @SerializedName("alias")
    @Param(description = "Alias")
    private String alias;

    @SerializedName("callerid")
    @Param(description = "Caller ID number")
    private String callerid;

    @SerializedName("subnets")
    @Param(description = "Allowed subnets, comma separated")
    private String subnets;

    @SerializedName("ipauth")
    @Param(description = "IP authentication, comma separated")
    private String ipauth;

    @SerializedName("channellimit")
    @Param(description = "Channel limit")
    private Integer channellimit;

    @SerializedName("geoip")
    @Param(description = "Geo-IP allow list")
    private String geoip;

    @SerializedName("state")
    @Param(description = "Active, PreActive or Removed")
    private String state;

    @SerializedName("regstate")
    @Param(description = "registered, unregistered or unknown")
    private String regstate;

    @SerializedName("reguseragent")
    @Param(description = "SIP user agent seen at the last registration poll")
    private String reguseragent;

    @SerializedName("regchecked")
    @Param(description = "Last registration poll")
    private Date regchecked;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainid;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("offeringid")
    @Param(description = "ID of the offering in force")
    private String offeringid;

    @SerializedName("offering")
    @Param(description = "Name of the offering in force")
    private String offering;

    @SerializedName("teamsdomain")
    @Param(description = "Teams Direct Routing domain")
    private String teamsdomain;

    @SerializedName("teamstenant")
    @Param(description = "Teams Operator Connect tenant")
    private String teamstenant;

    @SerializedName("parentsipuser")
    @Param(description = "The SIP trunk a Teams Direct Routing product sits on")
    private String parentsipuser;

    @SerializedName("numbers")
    @Param(description = "Numbers routed to this trunk, comma separated")
    private String numbers;

    @SerializedName("canedit")
    @Param(description = "The caller may edit alias, caller ID, subnets and channels")
    private Boolean canedit;

    @SerializedName("cancredentials")
    @Param(description = "The caller may rotate and reveal the SIP password")
    private Boolean cancredentials;

    @SerializedName("lastseen")
    @Param(description = "Last seen at the carrier")
    private Date lastseen;

    public VoiceTrunkResponse() {
        setObjectName("voicetrunk");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setType(String v) {
        this.type = v;
    }

    public void setCarrierid(String v) {
        this.carrierid = v;
    }

    public void setSipuser(String v) {
        this.sipuser = v;
    }

    public void setAlias(String v) {
        this.alias = v;
    }

    public void setCallerid(String v) {
        this.callerid = v;
    }

    public void setSubnets(String v) {
        this.subnets = v;
    }

    public void setIpauth(String v) {
        this.ipauth = v;
    }

    public void setChannellimit(Integer v) {
        this.channellimit = v;
    }

    public void setGeoip(String v) {
        this.geoip = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setRegstate(String v) {
        this.regstate = v;
    }

    public void setReguseragent(String v) {
        this.reguseragent = v;
    }

    public void setRegchecked(Date v) {
        this.regchecked = v;
    }

    public void setDomainid(String v) {
        this.domainid = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setOfferingid(String v) {
        this.offeringid = v;
    }

    public void setOffering(String v) {
        this.offering = v;
    }

    public void setTeamsdomain(String v) {
        this.teamsdomain = v;
    }

    public void setTeamstenant(String v) {
        this.teamstenant = v;
    }

    public void setParentsipuser(String v) {
        this.parentsipuser = v;
    }

    public void setNumbers(String v) {
        this.numbers = v;
    }

    public void setCanedit(Boolean v) {
        this.canedit = v;
    }

    public void setCancredentials(Boolean v) {
        this.cancredentials = v;
    }

    public void setLastseen(Date v) {
        this.lastseen = v;
    }
}
