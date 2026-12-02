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
package org.apache.cloudstack.recoverylabs.restore.api.response;

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** One restore point of a backup object, with the age Recovery Labs judges a stale backup by. */
public class RecoveryLabRestorePointResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the restore point (VBR)")
    private String id;

    @SerializedName("backupobjectid")
    @Param(description = "ID of the backup object (the VM in the backup)")
    private String backupObjectId;

    @SerializedName("backupobjectname")
    @Param(description = "Name of the VM in the backup")
    private String backupObjectName;

    @SerializedName("platform")
    @Param(description = "Platform of the backup, for example ProxmoxVE")
    private String platform;

    @SerializedName("sourceid")
    @Param(description = "ID of the source")
    private String sourceId;

    @SerializedName("sourcename")
    @Param(description = "Name of the source")
    private String sourceName;

    @SerializedName("creationtime")
    @Param(description = "When the restore point was made")
    private Date creationTime;

    @SerializedName("type")
    @Param(description = "Full or Increment")
    private String type;

    @SerializedName("agehours")
    @Param(description = "Age of the restore point in hours")
    private Long ageHours;

    @SerializedName("allowedoperations")
    @Param(description = "Operations the VBR allows on the point through its REST API (comma separated). Instant Recovery to Proxmox does not show here")
    private String allowedOperations;

    public RecoveryLabRestorePointResponse() {
        setObjectName("recoverylabrestorepoint");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setBackupObjectId(String v) {
        this.backupObjectId = v;
    }

    public void setBackupObjectName(String v) {
        this.backupObjectName = v;
    }

    public void setPlatform(String v) {
        this.platform = v;
    }

    public void setSourceId(String v) {
        this.sourceId = v;
    }

    public void setSourceName(String v) {
        this.sourceName = v;
    }

    public void setCreationTime(Date v) {
        this.creationTime = v;
    }

    public void setType(String v) {
        this.type = v;
    }

    public void setAgeHours(Long v) {
        this.ageHours = v;
    }

    public void setAllowedOperations(String v) {
        this.allowedOperations = v;
    }
}
