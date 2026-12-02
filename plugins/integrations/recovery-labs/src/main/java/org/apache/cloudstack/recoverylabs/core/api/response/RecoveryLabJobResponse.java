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

/** A verification job (DESIGN 3.4): what to verify, for whom. */
public class RecoveryLabJobResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the verification job")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the verification job")
    private String name;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id snapshot")
    private Long haloClientId;

    @SerializedName("sourceid")
    @Param(description = "ID of the source")
    private String sourceId;

    @SerializedName("sourcename")
    @Param(description = "Name of the source")
    private String sourceName;

    @SerializedName("labid")
    @Param(description = "ID of the lab")
    private String labId;

    @SerializedName("labname")
    @Param(description = "Name of the lab")
    private String labName;

    @SerializedName("restorepointpolicy")
    @Param(description = "latest or latest_older_than:<hours>")
    private String restorePointPolicy;

    @SerializedName("maxrpagehours")
    @Param(description = "A newer restore point than this is required, or the VM fails as a stale backup")
    private Integer maxRpAgeHours;

    @SerializedName("failurepolicy")
    @Param(description = "continue or stop_dependents")
    private String failurePolicy;

    @SerializedName("halonotes")
    @Param(description = "off, on_failure or always")
    private String haloNotes;

    @SerializedName("retentiondays")
    @Param(description = "Evidence retention override")
    private Integer retentionDays;

    @SerializedName("state")
    @Param(description = "Enabled or Disabled")
    private String state;

    @SerializedName("vms")
    @Param(description = "The VMs, boot groups, checks and evidence rules (JSON)")
    private String vms;

    @SerializedName("vmcount")
    @Param(description = "Number of VMs")
    private Integer vmCount;

    @SerializedName("lastresult")
    @Param(description = "Result of the latest finished run")
    private String lastResult;

    @SerializedName("laststatus")
    @Param(description = "Status of the latest run")
    private String lastStatus;

    @SerializedName("lastrun")
    @Param(description = "When the latest run was queued")
    private Date lastRun;

    @SerializedName("created")
    @Param(description = "When the job was created")
    private Date created;

    public RecoveryLabJobResponse() {
        setObjectName("recoverylabjob");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setHaloClientId(Long v) {
        this.haloClientId = v;
    }

    public void setSourceId(String v) {
        this.sourceId = v;
    }

    public void setSourceName(String v) {
        this.sourceName = v;
    }

    public void setLabId(String v) {
        this.labId = v;
    }

    public void setLabName(String v) {
        this.labName = v;
    }

    public void setRestorePointPolicy(String v) {
        this.restorePointPolicy = v;
    }

    public void setMaxRpAgeHours(Integer v) {
        this.maxRpAgeHours = v;
    }

    public void setFailurePolicy(String v) {
        this.failurePolicy = v;
    }

    public void setHaloNotes(String v) {
        this.haloNotes = v;
    }

    public void setRetentionDays(Integer v) {
        this.retentionDays = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setVms(String v) {
        this.vms = v;
    }

    public void setVmCount(Integer v) {
        this.vmCount = v;
    }

    public void setLastResult(String v) {
        this.lastResult = v;
    }

    public void setLastStatus(String v) {
        this.lastStatus = v;
    }

    public void setLastRun(Date v) {
        this.lastRun = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
