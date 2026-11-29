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
package org.apache.cloudstack.halopsa.assets.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** Admin view of the assets sync. */
public class HaloAssetStatusResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Always assets")
    private String id;

    @SerializedName("mode")
    @Param(description = "Effective assets write mode")
    private String mode;

    @SerializedName("typeconfigured")
    @Param(description = "The Halo asset type is configured")
    private boolean typeConfigured;

    @SerializedName("providerconfigured")
    @Param(description = "A HaloPSA provider is enabled")
    private boolean providerConfigured;

    @SerializedName("linksbystate")
    @Param(description = "JSON object: link counts per state")
    private String linksByState;

    @SerializedName("dirty")
    @Param(description = "Links marked for the next sync")
    private long dirty;

    @SerializedName("lastrun")
    @Param(description = "Last reconcile run")
    private Date lastRun;

    @SerializedName("lastsuccess")
    @Param(description = "Last successful reconcile run")
    private Date lastSuccess;

    @SerializedName("lasterror")
    @Param(description = "Last reconcile error")
    private String lastError;

    @SerializedName("consecutivefailures")
    @Param(description = "Failures in a row")
    private int consecutiveFailures;

    @SerializedName("lastsummary")
    @Param(description = "JSON object: plan counts of the last run")
    private String lastSummary;

    @SerializedName("outboxstates")
    @Param(description = "JSON object: assets outbox rows per state")
    private String outboxStates;

    public HaloAssetStatusResponse() {
        setObjectName("haloassetstatus");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public boolean isTypeConfigured() {
        return typeConfigured;
    }

    public void setTypeConfigured(boolean typeConfigured) {
        this.typeConfigured = typeConfigured;
    }

    public boolean isProviderConfigured() {
        return providerConfigured;
    }

    public void setProviderConfigured(boolean providerConfigured) {
        this.providerConfigured = providerConfigured;
    }

    public String getLinksByState() {
        return linksByState;
    }

    public void setLinksByState(String linksByState) {
        this.linksByState = linksByState;
    }

    public long getDirty() {
        return dirty;
    }

    public void setDirty(long dirty) {
        this.dirty = dirty;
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

    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public void setConsecutiveFailures(int consecutiveFailures) {
        this.consecutiveFailures = consecutiveFailures;
    }

    public String getLastSummary() {
        return lastSummary;
    }

    public void setLastSummary(String lastSummary) {
        this.lastSummary = lastSummary;
    }

    public String getOutboxStates() {
        return outboxStates;
    }

    public void setOutboxStates(String outboxStates) {
        this.outboxStates = outboxStates;
    }
}
