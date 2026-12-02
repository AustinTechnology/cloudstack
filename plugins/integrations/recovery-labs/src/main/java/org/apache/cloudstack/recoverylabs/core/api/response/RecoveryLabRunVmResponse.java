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

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** One VM of a run (DESIGN 3.6). */
public class RecoveryLabRunVmResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the run VM")
    private String id;

    @SerializedName("runid")
    @Param(description = "ID of the run")
    private String runId;

    @SerializedName("name")
    @Param(description = "Name of the VM")
    private String name;

    @SerializedName("bootgroup")
    @Param(description = "Boot group")
    private Integer bootGroup;

    @SerializedName("required")
    @Param(description = "A required VM that fails makes the run Not verified")
    private Boolean required;

    @SerializedName("restorepointid")
    @Param(description = "Restore point used")
    private String restorePointId;

    @SerializedName("restorepointtime")
    @Param(description = "When the restore point was taken")
    private Date restorePointTime;

    @SerializedName("rpoageseconds")
    @Param(description = "Age of the restore point when the run started")
    private Long rpoAgeSeconds;

    @SerializedName("state")
    @Param(description = "PENDING, RESTORING, RESTORED, ISOLATED, BOOTING, HEALTHY, UNHEALTHY, TIMED_OUT or SKIPPED")
    private String state;

    @SerializedName("checks")
    @Param(description = "Result of each check (JSON)")
    private String checks;

    @SerializedName("screenshotid")
    @Param(description = "Evidence id of the console screenshot")
    private String screenshotId;

    @SerializedName("fileevidenceids")
    @Param(description = "Evidence ids of the file proofs")
    private String fileEvidenceIds;

    @SerializedName("bootseconds")
    @Param(description = "Seconds from power on to the checks passing")
    private Integer bootSeconds;

    @SerializedName("warnings")
    @Param(description = "Warnings of the VM")
    private String warnings;

    @SerializedName("error")
    @Param(description = "Why the VM failed")
    private String error;

    @SerializedName("labnode")
    @Param(description = "Hypervisor node")
    private String labNode;

    @SerializedName("labvmid")
    @Param(description = "Lab VM id on the hypervisor")
    private String labVmId;

    public RecoveryLabRunVmResponse() {
        setObjectName("recoverylabrunvm");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setRunId(String v) {
        this.runId = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setBootGroup(Integer v) {
        this.bootGroup = v;
    }

    public void setRequired(Boolean v) {
        this.required = v;
    }

    public void setRestorePointId(String v) {
        this.restorePointId = v;
    }

    public void setRestorePointTime(Date v) {
        this.restorePointTime = v;
    }

    public void setRpoAgeSeconds(Long v) {
        this.rpoAgeSeconds = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setChecks(String v) {
        this.checks = v;
    }

    public void setScreenshotId(String v) {
        this.screenshotId = v;
    }

    public void setFileEvidenceIds(String v) {
        this.fileEvidenceIds = v;
    }

    public void setBootSeconds(Integer v) {
        this.bootSeconds = v;
    }

    public void setWarnings(String v) {
        this.warnings = v;
    }

    public void setError(String v) {
        this.error = v;
    }

    public void setLabNode(String v) {
        this.labNode = v;
    }

    public void setLabVmId(String v) {
        this.labVmId = v;
    }
}
