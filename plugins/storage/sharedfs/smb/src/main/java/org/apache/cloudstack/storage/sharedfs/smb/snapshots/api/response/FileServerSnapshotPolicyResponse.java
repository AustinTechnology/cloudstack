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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** The snapshot policy of a file server. */
public class FileServerSnapshotPolicyResponse extends BaseResponse {
    @SerializedName("fileserverid")
    @Param(description = "ID of the file server")
    private String fileServerId;

    @SerializedName("schedule")
    @Param(description = "off, hourly or daily")
    private String schedule;

    @SerializedName("hours")
    @Param(description = "Hours of the day, comma separated, in the time zone of the policy")
    private String hours;

    @SerializedName("days")
    @Param(description = "Days of the week, comma separated (MON,TUE,...)")
    private String days;

    @SerializedName("timezone")
    @Param(description = "Time zone the hours and days are in")
    private String timezone;

    @SerializedName("keephourly")
    @Param(description = "Newest scheduled snapshots kept")
    private Integer keepHourly;

    @SerializedName("keepdaily")
    @Param(description = "Days of which the last scheduled snapshot is kept")
    private Integer keepDaily;

    @SerializedName("keepweekly")
    @Param(description = "Weeks of which the last scheduled snapshot is kept")
    private Integer keepWeekly;

    @SerializedName("maxkeep")
    @Param(description = "Most scheduled snapshots that may be kept (fileshares.snapshot.max.keep)")
    private Integer maxKeep;

    @SerializedName("isdefault")
    @Param(description = "True when no policy was saved yet and the default applies")
    private Boolean isDefault;

    @SerializedName("nextrun")
    @Param(description = "When the next scheduled snapshot is due")
    private Date nextRun;

    @SerializedName("lastsuccess")
    @Param(description = "When the last snapshot (any kind) was taken")
    private Date lastSuccess;

    @SerializedName("failedruns")
    @Param(description = "Consecutive scheduled snapshots that failed")
    private Long failedRuns;

    public FileServerSnapshotPolicyResponse() {
        setObjectName("fileserversnapshotpolicy");
    }

    public void setFileServerId(String v) {
        this.fileServerId = v;
    }

    public void setSchedule(String v) {
        this.schedule = v;
    }

    public void setHours(String v) {
        this.hours = v;
    }

    public void setDays(String v) {
        this.days = v;
    }

    public void setTimezone(String v) {
        this.timezone = v;
    }

    public void setKeepHourly(Integer v) {
        this.keepHourly = v;
    }

    public void setKeepDaily(Integer v) {
        this.keepDaily = v;
    }

    public void setKeepWeekly(Integer v) {
        this.keepWeekly = v;
    }

    public void setMaxKeep(Integer v) {
        this.maxKeep = v;
    }

    public void setIsDefault(Boolean v) {
        this.isDefault = v;
    }

    public void setNextRun(Date v) {
        this.nextRun = v;
    }

    public void setLastSuccess(Date v) {
        this.lastSuccess = v;
    }

    public void setFailedRuns(Long v) {
        this.failedRuns = v;
    }
}
