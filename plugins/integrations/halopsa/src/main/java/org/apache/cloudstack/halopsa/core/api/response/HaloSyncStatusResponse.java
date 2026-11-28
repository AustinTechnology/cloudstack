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
package org.apache.cloudstack.halopsa.core.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloSyncStatusResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Stream name")
    private String id;

    @SerializedName("stream")
    @Param(description = "Sync stream")
    private String stream;

    @SerializedName("lastrun")
    @Param(description = "Last run")
    private Date lastRun;

    @SerializedName("lastsuccess")
    @Param(description = "Last success")
    private Date lastSuccess;

    @SerializedName("lasterror")
    @Param(description = "Last error")
    private String lastError;

    @SerializedName("consecutivefailures")
    @Param(description = "Failures in a row")
    private Integer consecutiveFailures;

    @SerializedName("cursor")
    @Param(description = "Stored cursor")
    private String cursor;

    @SerializedName("registered")
    @Param(description = "Whether a lane registered the stream in this server")
    private Boolean registered;

    public HaloSyncStatusResponse() {
        setObjectName("halosyncstatus");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getStream() {
        return stream;
    }

    public void setStream(String stream) {
        this.stream = stream;
    }

    public Date getLastRun() {
        return lastRun;
    }

    public void setLastRun(Date lastRun) {
        this.lastRun = lastRun;
    }

    public Date getLastSuccess() {
        return lastSuccess;
    }

    public void setLastSuccess(Date lastSuccess) {
        this.lastSuccess = lastSuccess;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public Integer getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public void setConsecutiveFailures(Integer consecutiveFailures) {
        this.consecutiveFailures = consecutiveFailures;
    }

    public String getCursor() {
        return cursor;
    }

    public void setCursor(String cursor) {
        this.cursor = cursor;
    }

    public Boolean getRegistered() {
        return registered;
    }

    public void setRegistered(Boolean registered) {
        this.registered = registered;
    }
}
