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
package org.apache.cloudstack.recoverylabs.schedule.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A schedule of a verification job (DESIGN 3.5), with the job and domain names next to their IDs. */
public class RecoveryLabScheduleResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the schedule")
    private String id;

    @SerializedName("verificationjobid")
    @Param(description = "ID of the verification job")
    private String verificationJobId;

    @SerializedName("verificationjobname")
    @Param(description = "Name of the verification job")
    private String verificationJobName;

    @SerializedName("domainid")
    @Param(description = "ID of the domain that owns the job")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the domain that owns the job")
    private String domain;

    @SerializedName("cron")
    @Param(description = "Five-field cron, read in the timezone")
    private String cron;

    @SerializedName("timezone")
    @Param(description = "Time zone of the cron (recoverylabs.timezone)")
    private String timezone;

    @SerializedName("windowendminutes")
    @Param(description = "The run must start within this many minutes of the fire time, or it is cancelled and recorded as skipped")
    private Integer windowEndMinutes;

    @SerializedName("state")
    @Param(description = "Active or Paused")
    private String state;

    @SerializedName("nextfire")
    @Param(description = "When the schedule fires next (empty while paused)")
    private Date nextFire;

    @SerializedName("nextfireshown")
    @Param(description = "Next fire in the schedule time zone, for display")
    private String nextFireShown;

    @SerializedName("lastfire")
    @Param(description = "When the schedule last fired")
    private Date lastFire;

    @SerializedName("lastfireshown")
    @Param(description = "Last fire in the schedule time zone, for display")
    private String lastFireShown;

    @SerializedName("lastrunid")
    @Param(description = "ID of the run the last fire queued")
    private String lastRunId;

    @SerializedName("lastrunresult")
    @Param(description = "Result of that run")
    private String lastRunResult;

    @SerializedName("lastrunstatus")
    @Param(description = "Status of that run")
    private String lastRunStatus;

    @SerializedName("nocapacityskips")
    @Param(description = "Scheduled runs in a row that waited out their window without capacity (three raise an alert)")
    private Integer noCapacitySkips;

    @SerializedName("createdby")
    @Param(description = "User who created the schedule")
    private String createdBy;

    @SerializedName("created")
    @Param(description = "When the schedule was created")
    private Date created;

    public RecoveryLabScheduleResponse() {
        setObjectName("recoverylabschedule");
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

    public void setCron(String v) {
        this.cron = v;
    }

    public void setTimezone(String v) {
        this.timezone = v;
    }

    public void setWindowEndMinutes(Integer v) {
        this.windowEndMinutes = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setNextFire(Date v) {
        this.nextFire = v;
    }

    public void setNextFireShown(String v) {
        this.nextFireShown = v;
    }

    public void setLastFire(Date v) {
        this.lastFire = v;
    }

    public void setLastFireShown(String v) {
        this.lastFireShown = v;
    }

    public void setLastRunId(String v) {
        this.lastRunId = v;
    }

    public void setLastRunResult(String v) {
        this.lastRunResult = v;
    }

    public void setLastRunStatus(String v) {
        this.lastRunStatus = v;
    }

    public void setNoCapacitySkips(Integer v) {
        this.noCapacitySkips = v;
    }

    public void setCreatedBy(String v) {
        this.createdBy = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
