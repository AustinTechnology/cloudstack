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

/** A reusable sandbox definition (DESIGN 3.3). */
public class RecoveryLabResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the lab")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the lab")
    private String name;

    @SerializedName("targetid")
    @Param(description = "ID of the restore target (restore lane)")
    private String targetId;

    @SerializedName("targetname")
    @Param(description = "Name of the restore target")
    private String targetName;

    @SerializedName("networktemplate")
    @Param(description = "isolated (a pool VLAN with no gateway)")
    private String networkTemplate;

    @SerializedName("maxvms")
    @Param(description = "Most VMs in one run")
    private Integer maxVms;

    @SerializedName("maxvcpu")
    @Param(description = "Most vCPU in one run")
    private Integer maxVcpu;

    @SerializedName("maxramgb")
    @Param(description = "Most RAM (GB) in one run")
    private Integer maxRamGb;

    @SerializedName("maxdiskgb")
    @Param(description = "Most disk (GB) in one run")
    private Integer maxDiskGb;

    @SerializedName("maxconcurrentruns")
    @Param(description = "Runs this lab may run at once")
    private Integer maxConcurrentRuns;

    @SerializedName("nodeaffinity")
    @Param(description = "Node a run is pinned to, if any")
    private String nodeAffinity;

    @SerializedName("verifier")
    @Param(description = "Verifier VM settings (JSON)")
    private String verifier;

    @SerializedName("created")
    @Param(description = "When the lab was created")
    private Date created;

    public RecoveryLabResponse() {
        setObjectName("recoverylab");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setTargetId(String v) {
        this.targetId = v;
    }

    public void setTargetName(String v) {
        this.targetName = v;
    }

    public void setNetworkTemplate(String v) {
        this.networkTemplate = v;
    }

    public void setMaxVms(Integer v) {
        this.maxVms = v;
    }

    public void setMaxVcpu(Integer v) {
        this.maxVcpu = v;
    }

    public void setMaxRamGb(Integer v) {
        this.maxRamGb = v;
    }

    public void setMaxDiskGb(Integer v) {
        this.maxDiskGb = v;
    }

    public void setMaxConcurrentRuns(Integer v) {
        this.maxConcurrentRuns = v;
    }

    public void setNodeAffinity(String v) {
        this.nodeAffinity = v;
    }

    public void setVerifier(String v) {
        this.verifier = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
