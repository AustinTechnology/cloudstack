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
package org.apache.cloudstack.voice.pbx.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A PBX with its setup, watchdog and health state. Credentials and passwords are never returned. */
public class VoicePbxInfoResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the PBX")
    private String id;

    @SerializedName("kind")
    @Param(description = "yeastar_pse, 3cx, ata or other")
    private String kind;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("vmid")
    @Param(description = "CloudStack VM ID")
    private String vmId;

    @SerializedName("vmstate")
    @Param(description = "State of the CloudStack VM (Running, Stopped, ...)")
    private String vmState;

    @SerializedName("baseurl")
    @Param(description = "API base URL (Root Admin only)")
    private String baseUrl;

    @SerializedName("adminusername")
    @Param(description = "Administrator user name of the PBX web interface (not a secret)")
    private String adminUsername;

    @SerializedName("version")
    @Param(description = "Firmware version")
    private String version;

    @SerializedName("health")
    @Param(description = "unknown, ok, degraded or down")
    private String health;

    @SerializedName("setupstate")
    @Param(description = "none, pending, running, completed, failed or stopped_by_watchdog")
    private String setupState;

    @SerializedName("watchdogminutes")
    @Param(description = "Minutes until the setup-wizard watchdog stops the VM; empty when the PBX is not in setup")
    private Integer watchdogMinutes;

    @SerializedName("domainid")
    @Param(description = "ID of the customer domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the customer domain")
    private String domain;

    @SerializedName("trunksipuser")
    @Param(description = "SIP user of the PBX trunk")
    private String trunkSipUser;

    @SerializedName("trunkalias")
    @Param(description = "Alias of the PBX trunk")
    private String trunkAlias;

    @SerializedName("extensions")
    @Param(description = "Number of extensions on the PBX")
    private Integer extensions;

    @SerializedName("extensionsonline")
    @Param(description = "Extensions registered now")
    private Integer extensionsOnline;

    @SerializedName("extensioncapacity")
    @Param(description = "Extension capacity of the licence")
    private Integer extensionCapacity;

    @SerializedName("phones")
    @Param(description = "Deskphones on the PBX")
    private Integer phones;

    @SerializedName("hasadminpassword")
    @Param(description = "Whether a generated admin password is stored (reveal with revealVoicePbxAdminPassword)")
    private Boolean hasAdminPassword;

    @SerializedName("hasapicredentials")
    @Param(description = "Whether API credentials are stored")
    private Boolean hasApiCredentials;

    @SerializedName("migrating")
    @Param(description = "A 3CX system that is being migrated to Yeastar PSE")
    private Boolean migrating;

    @SerializedName("lastsync")
    @Param(description = "Last successful poll")
    private Date lastSync;

    @SerializedName("voicejobid")
    @Param(description = "ID of the setup job (listVoiceJobs, resource type pbx)")
    private String jobId;

    @SerializedName("message")
    @Param(description = "What happened")
    private String message;

    public VoicePbxInfoResponse() {
        setObjectName("voicepbx");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setVmId(String v) {
        this.vmId = v;
    }

    public void setVmState(String v) {
        this.vmState = v;
    }

    public void setBaseUrl(String v) {
        this.baseUrl = v;
    }

    public void setVersion(String v) {
        this.version = v;
    }

    public void setHealth(String v) {
        this.health = v;
    }

    public void setSetupState(String v) {
        this.setupState = v;
    }

    public void setWatchdogMinutes(Integer v) {
        this.watchdogMinutes = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setTrunkSipUser(String v) {
        this.trunkSipUser = v;
    }

    public void setTrunkAlias(String v) {
        this.trunkAlias = v;
    }

    public void setExtensions(Integer v) {
        this.extensions = v;
    }

    public void setExtensionsOnline(Integer v) {
        this.extensionsOnline = v;
    }

    public void setExtensionCapacity(Integer v) {
        this.extensionCapacity = v;
    }

    public void setPhones(Integer v) {
        this.phones = v;
    }

    public void setAdminUsername(String v) {
        this.adminUsername = v;
    }

    public void setHasAdminPassword(Boolean v) {
        this.hasAdminPassword = v;
    }

    public void setHasApiCredentials(Boolean v) {
        this.hasApiCredentials = v;
    }

    public void setMigrating(Boolean v) {
        this.migrating = v;
    }

    public void setLastSync(Date v) {
        this.lastSync = v;
    }

    public void setJobId(String v) {
        this.jobId = v;
    }

    public void setMessage(String v) {
        this.message = v;
    }

}
