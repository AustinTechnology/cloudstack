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

/** A verification run (DESIGN 3.6). */
public class RecoveryLabRunResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the run")
    private String id;

    @SerializedName("verificationjobid")
    @Param(description = "ID of the verification job")
    private String verificationJobId;

    @SerializedName("verificationjobname")
    @Param(description = "Name of the verification job")
    private String verificationJobName;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id snapshot")
    private Long haloClientId;

    @SerializedName("labname")
    @Param(description = "Name of the lab")
    private String labName;

    @SerializedName("sourcename")
    @Param(description = "Name of the source")
    private String sourceName;

    @SerializedName("trigger")
    @Param(description = "schedule, manual or failover_test")
    private String trigger;

    @SerializedName("startedby")
    @Param(description = "Who started it")
    private String startedBy;

    @SerializedName("phase")
    @Param(description = "QUEUED, ADMITTED, PREPARING, RESTORING, ISOLATING, BOOT_GROUP, EVIDENCE, TEARDOWN, REPORTING or DONE")
    private String phase;

    @SerializedName("status")
    @Param(description = "In Progress, Input Required, Completed or Failed")
    private String status;

    @SerializedName("result")
    @Param(description = "Verified, Verified with warnings, Not verified, Error or Cancelled")
    private String result;

    @SerializedName("vlan")
    @Param(description = "Lab VLAN of the run")
    private Integer vlan;

    @SerializedName("queued")
    @Param(description = "When the run was queued")
    private Date queued;

    @SerializedName("started")
    @Param(description = "When the run started")
    private Date started;

    @SerializedName("ended")
    @Param(description = "When the run finished")
    private Date ended;

    @SerializedName("durationseconds")
    @Param(description = "Run time")
    private Long durationSeconds;

    @SerializedName("dryrun")
    @Param(description = "A dry run restores nothing")
    private Boolean dryRun;

    @SerializedName("teardownincomplete")
    @Param(description = "A leftover is still present and the lab VLAN is quarantined")
    private Boolean teardownIncomplete;

    @SerializedName("queuereason")
    @Param(description = "Why a queued run has not started")
    private String queueReason;

    @SerializedName("message")
    @Param(description = "Summary or error of the run")
    private String message;

    @SerializedName("manifestsha256")
    @Param(description = "SHA-256 of the evidence manifest")
    private String manifestSha256;

    public RecoveryLabRunResponse() {
        setObjectName("recoverylabrun");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setVerificationJobId(String v) {
        this.verificationJobId = v;
    }

    public void setVerificationJobName(String v) {
        this.verificationJobName = v;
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

    public void setLabName(String v) {
        this.labName = v;
    }

    public void setSourceName(String v) {
        this.sourceName = v;
    }

    public void setTrigger(String v) {
        this.trigger = v;
    }

    public void setStartedBy(String v) {
        this.startedBy = v;
    }

    public void setPhase(String v) {
        this.phase = v;
    }

    public void setStatus(String v) {
        this.status = v;
    }

    public void setResult(String v) {
        this.result = v;
    }

    public void setVlan(Integer v) {
        this.vlan = v;
    }

    public void setQueued(Date v) {
        this.queued = v;
    }

    public void setStarted(Date v) {
        this.started = v;
    }

    public void setEnded(Date v) {
        this.ended = v;
    }

    public void setDurationSeconds(Long v) {
        this.durationSeconds = v;
    }

    public void setDryRun(Boolean v) {
        this.dryRun = v;
    }

    public void setTeardownIncomplete(Boolean v) {
        this.teardownIncomplete = v;
    }

    public void setQueueReason(String v) {
        this.queueReason = v;
    }

    public void setMessage(String v) {
        this.message = v;
    }

    public void setManifestSha256(String v) {
        this.manifestSha256 = v;
    }
}
