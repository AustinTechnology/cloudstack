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

/** A registered or provisioned PBX. Credentials and passwords are never returned. */
public class VoicePbxResponse extends BaseResponse {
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

    @SerializedName("baseurl")
    @Param(description = "API base URL")
    private String baseUrl;

    @SerializedName("adminusername")
    @Param(description = "Administrator user name of the PBX web interface (not a secret)")
    private String adminUsername;

    @SerializedName("tlspinned")
    @Param(description = "Whether a TLS certificate pin is set")
    private Boolean tlsPinned;

    @SerializedName("hasapicredentials")
    @Param(description = "Whether API credentials are stored")
    private Boolean hasApiCredentials;

    @SerializedName("hasadminpassword")
    @Param(description = "Whether an admin password is stored")
    private Boolean hasAdminPassword;

    @SerializedName("version")
    @Param(description = "Firmware version")
    private String version;

    @SerializedName("health")
    @Param(description = "unknown, ok, degraded or down")
    private String health;

    @SerializedName("setupstate")
    @Param(description = "Setup state")
    private String setupState;

    @SerializedName("domainid")
    @Param(description = "ID of the customer domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the customer domain")
    private String domainName;

    @SerializedName("lastsync")
    @Param(description = "Last poll")
    private Date lastSync;

    public VoicePbxResponse() {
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

    public void setBaseUrl(String v) {
        this.baseUrl = v;
    }

    public void setTlsPinned(Boolean v) {
        this.tlsPinned = v;
    }

    public void setHasApiCredentials(Boolean v) {
        this.hasApiCredentials = v;
    }

    public void setHasAdminPassword(Boolean v) {
        this.hasAdminPassword = v;
    }

    public void setAdminUsername(String v) {
        this.adminUsername = v;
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

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setLastSync(Date v) {
        this.lastSync = v;
    }
}
