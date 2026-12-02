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
package org.apache.cloudstack.recoverylabs.core.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A machine in a VBR backup, with the customer proposed (DESIGN 5.3). */
public class RecoveryLabBackupObjectResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "VBR backup object id")
    private String id;

    @SerializedName("objectid")
    @Param(description = "Hypervisor VM id (Proxmox SMBIOS UUID, Hyper-V GUID)")
    private String objectId;

    @SerializedName("name")
    @Param(description = "Name of the VM")
    private String name;

    @SerializedName("platform")
    @Param(description = "Backup platform")
    private String platform;

    @SerializedName("restorepointscount")
    @Param(description = "Restore points")
    private Integer restorePointsCount;

    @SerializedName("backupid")
    @Param(description = "VBR backup id")
    private String backupId;

    @SerializedName("vspccompany")
    @Param(description = "VSPC company of the backup job")
    private String vspcCompany;

    @SerializedName("suggesteddomainid")
    @Param(description = "Domain proposed from the company name (the admin confirms it)")
    private String suggestedDomainId;

    @SerializedName("suggesteddomain")
    @Param(description = "Name of the proposed domain")
    private String suggestedDomain;

    @SerializedName("haloclientid")
    @Param(description = "Halo client of the proposed domain")
    private Long haloClientId;

    public RecoveryLabBackupObjectResponse() {
        setObjectName("recoverylabbackupobject");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setObjectId(String v) {
        this.objectId = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setPlatform(String v) {
        this.platform = v;
    }

    public void setRestorePointsCount(Integer v) {
        this.restorePointsCount = v;
    }

    public void setBackupId(String v) {
        this.backupId = v;
    }

    public void setVspcCompany(String v) {
        this.vspcCompany = v;
    }

    public void setSuggestedDomainId(String v) {
        this.suggestedDomainId = v;
    }

    public void setSuggestedDomain(String v) {
        this.suggestedDomain = v;
    }

    public void setHaloClientId(Long v) {
        this.haloClientId = v;
    }
}
