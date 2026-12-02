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

/** Capacity of a restore target as admission sees it (DESIGN 4.5). */
public class RecoveryLabCapacityResponse extends BaseResponse {
    @SerializedName("targetid")
    @Param(description = "ID of the target")
    private String targetId;

    @SerializedName("targetname")
    @Param(description = "Name of the target")
    private String targetName;

    @SerializedName("kind")
    @Param(description = "proxmox or kvm")
    private String kind;

    @SerializedName("freerammb")
    @Param(description = "Real free RAM of the target (-1 unknown)")
    private Long freeRamMb;

    @SerializedName("runninglabrammb")
    @Param(description = "RAM used by labs that are running")
    private Long runningLabRamMb;

    @SerializedName("failoverreserverammb")
    @Param(description = "RAM kept free for a failover")
    private Long failoverReserveRamMb;

    @SerializedName("availablerammb")
    @Param(description = "RAM a new run may use (-1 unknown)")
    private Long availableRamMb;

    @SerializedName("stagingfreegb")
    @Param(description = "Free staging space (-1 unknown)")
    private Long stagingFreeGb;

    @SerializedName("runsinprogress")
    @Param(description = "Runs in progress on the target")
    private Integer runsInProgress;

    @SerializedName("maxconcurrentruns")
    @Param(description = "Runs the target may run at once")
    private Integer maxConcurrentRuns;

    @SerializedName("queuedruns")
    @Param(description = "Queued runs for labs on the target")
    private Integer queuedRuns;

    @SerializedName("detail")
    @Param(description = "Notes from the capacity probe")
    private String detail;

    public RecoveryLabCapacityResponse() {
        setObjectName("recoverylabcapacity");
    }

    public void setTargetId(String v) {
        this.targetId = v;
    }

    public void setTargetName(String v) {
        this.targetName = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setFreeRamMb(Long v) {
        this.freeRamMb = v;
    }

    public void setRunningLabRamMb(Long v) {
        this.runningLabRamMb = v;
    }

    public void setFailoverReserveRamMb(Long v) {
        this.failoverReserveRamMb = v;
    }

    public void setAvailableRamMb(Long v) {
        this.availableRamMb = v;
    }

    public void setStagingFreeGb(Long v) {
        this.stagingFreeGb = v;
    }

    public void setRunsInProgress(Integer v) {
        this.runsInProgress = v;
    }

    public void setMaxConcurrentRuns(Integer v) {
        this.maxConcurrentRuns = v;
    }

    public void setQueuedRuns(Integer v) {
        this.queuedRuns = v;
    }

    public void setDetail(String v) {
        this.detail = v;
    }
}
