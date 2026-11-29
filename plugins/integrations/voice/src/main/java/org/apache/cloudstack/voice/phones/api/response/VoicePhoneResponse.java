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
package org.apache.cloudstack.voice.phones.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A deskphone. The RPS PIN is never part of it (see getVoicePhoneRpsPin). */
public class VoicePhoneResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the phone")
    private String id;

    @SerializedName("mac")
    @Param(description = "MAC address, 12 hex digits")
    private String mac;

    @SerializedName("vendor")
    @Param(description = "Vendor (Yealink)")
    private String vendor;

    @SerializedName("model")
    @Param(description = "Model")
    private String model;

    @SerializedName("firmware")
    @Param(description = "Firmware version the PBX last saw")
    private String firmware;

    @SerializedName("firmwareoutdated")
    @Param(description = "True when a newer firmware than this was seen on another phone of the same model")
    private Boolean firmwareOutdated;

    @SerializedName("templatename")
    @Param(description = "PBX provisioning template")
    private String templateName;

    @SerializedName("pbxid")
    @Param(description = "ID of the PBX that manages the phone")
    private String pbxId;

    @SerializedName("pbxname")
    @Param(description = "Name of the PBX")
    private String pbxName;

    @SerializedName("pbxurl")
    @Param(description = "Admin URL of the PBX: upgrade firmware there (Open in PBX)")
    private String pbxUrl;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain (the PBX's domain)")
    private String domainId;

    @SerializedName("domainname")
    @Param(description = "Name of the owning domain")
    private String domainName;

    @SerializedName("extension")
    @Param(description = "Assigned extension number")
    private String extension;

    @SerializedName("extensionname")
    @Param(description = "Assigned extension name")
    private String extensionName;

    @SerializedName("provisioningmethod")
    @Param(description = "rps, rps_fqdn, pnp, dhcp, ...")
    private String provisioningMethod;

    @SerializedName("regstatus")
    @Param(description = "Registered or Unregistered (the assigned extension's state on the PBX)")
    private String regStatus;

    @SerializedName("state")
    @Param(description = "Active, Missing or Removed")
    private String state;

    @SerializedName("lastseen")
    @Param(description = "Last time the PBX listed the phone")
    private Date lastSeen;

    @SerializedName("firstseen")
    @Param(description = "First time the phone was seen")
    private Date firstSeen;

    @SerializedName("canchangeextension")
    @Param(description = "Whether the caller may change the extension (admin, or a Domain Admin with voice.selfservice.phone.extension on)")
    private Boolean canChangeExtension;

    public VoicePhoneResponse() {
        setObjectName("voicephone");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setMac(String v) {
        this.mac = v;
    }

    public void setVendor(String v) {
        this.vendor = v;
    }

    public void setModel(String v) {
        this.model = v;
    }

    public void setFirmware(String v) {
        this.firmware = v;
    }

    public void setFirmwareOutdated(Boolean v) {
        this.firmwareOutdated = v;
    }

    public void setTemplateName(String v) {
        this.templateName = v;
    }

    public void setPbxId(String v) {
        this.pbxId = v;
    }

    public void setPbxName(String v) {
        this.pbxName = v;
    }

    public void setPbxUrl(String v) {
        this.pbxUrl = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setExtension(String v) {
        this.extension = v;
    }

    public void setExtensionName(String v) {
        this.extensionName = v;
    }

    public void setProvisioningMethod(String v) {
        this.provisioningMethod = v;
    }

    public void setRegStatus(String v) {
        this.regStatus = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setLastSeen(Date v) {
        this.lastSeen = v;
    }

    public void setFirstSeen(Date v) {
        this.firstSeen = v;
    }

    public void setCanChangeExtension(Boolean v) {
        this.canChangeExtension = v;
    }
}
