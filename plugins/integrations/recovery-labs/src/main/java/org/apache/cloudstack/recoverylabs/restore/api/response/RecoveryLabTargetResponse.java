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

/** A place labs run (DESIGN 3.2). The token secret is write-only: only {@code hastokensecret} says it is stored. */
public class RecoveryLabTargetResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the target")
    private String id;

    @SerializedName("targetid")
    @Param(description = "The target's numeric id. createRecoveryLab takes this as targetid (core addresses a target by it)")
    private String targetId;

    @SerializedName("name")
    @Param(description = "Name of the target")
    private String name;

    @SerializedName("kind")
    @Param(description = "proxmox (an External cluster) or kvm (a native cluster, phase 1c)")
    private String kind;

    @SerializedName("clusterid")
    @Param(description = "ID of the CloudStack cluster")
    private String clusterId;

    @SerializedName("clustername")
    @Param(description = "Name of the CloudStack cluster")
    private String clusterName;

    @SerializedName("pveapi")
    @Param(description = "Proxmox API address")
    private String pveApi;

    @SerializedName("tokenid")
    @Param(description = "Lab API token id, user@realm!name")
    private String tokenId;

    @SerializedName("hastokensecret")
    @Param(description = "Whether a token secret is stored (it is never returned)")
    private Boolean hasTokenSecret;

    @SerializedName("validatessl")
    @Param(description = "Whether the Proxmox certificate is validated")
    private Boolean validateSsl;

    @SerializedName("pool")
    @Param(description = "Proxmox pool that holds lab VMs")
    private String pool;

    @SerializedName("vmidmin")
    @Param(description = "First VMID of the lab range")
    private Integer vmidMin;

    @SerializedName("vmidmax")
    @Param(description = "Last VMID of the lab range")
    private Integer vmidMax;

    @SerializedName("tag")
    @Param(description = "Proxmox tag that marks lab VMs")
    private String tag;

    @SerializedName("bridge")
    @Param(description = "Node bridge that carries the lab VLANs")
    private String bridge;

    @SerializedName("stagingstorage")
    @Param(description = "Storage Instant Recovery runs its disks from")
    private String stagingStorage;

    @SerializedName("restorestorage")
    @Param(description = "Storage a full restore writes to")
    private String restoreStorage;

    @SerializedName("verifiertemplate")
    @Param(description = "VMID of the rl-verifier template")
    private String verifierTemplate;

    @SerializedName("workerid")
    @Param(description = "ID (UUID) of the lab worker that serves this target")
    private String workerId;

    @SerializedName("maxconcurrentruns")
    @Param(description = "Runs the target may take at once")
    private Integer maxConcurrentRuns;

    @SerializedName("driver")
    @Param(description = "The driver a restore to this target uses now (recoverylabs.restore.driver, or lab-clone while the test driver is on)")
    private String driver;

    @SerializedName("readiness")
    @Param(description = "Ready, Not ready or Unknown")
    private String readiness;

    @SerializedName("readinessdetail")
    @Param(description = "One line per check, each starting OK, WARN or FAIL")
    private String readinessDetail;

    @SerializedName("nodes")
    @Param(description = "The online Proxmox nodes, from the last test")
    private String nodes;

    @SerializedName("lasttested")
    @Param(description = "When the target was last tested")
    private Date lastTested;

    @SerializedName("created")
    @Param(description = "When the target was added")
    private Date created;

    public RecoveryLabTargetResponse() {
        setObjectName("recoverylabtarget");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setTargetId(String v) {
        this.targetId = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setClusterId(String v) {
        this.clusterId = v;
    }

    public void setClusterName(String v) {
        this.clusterName = v;
    }

    public void setPveApi(String v) {
        this.pveApi = v;
    }

    public void setTokenId(String v) {
        this.tokenId = v;
    }

    public void setHasTokenSecret(Boolean v) {
        this.hasTokenSecret = v;
    }

    public void setValidateSsl(Boolean v) {
        this.validateSsl = v;
    }

    public void setPool(String v) {
        this.pool = v;
    }

    public void setVmidMin(Integer v) {
        this.vmidMin = v;
    }

    public void setVmidMax(Integer v) {
        this.vmidMax = v;
    }

    public void setTag(String v) {
        this.tag = v;
    }

    public void setBridge(String v) {
        this.bridge = v;
    }

    public void setStagingStorage(String v) {
        this.stagingStorage = v;
    }

    public void setRestoreStorage(String v) {
        this.restoreStorage = v;
    }

    public void setVerifierTemplate(String v) {
        this.verifierTemplate = v;
    }

    public void setWorkerId(String v) {
        this.workerId = v;
    }

    public void setMaxConcurrentRuns(Integer v) {
        this.maxConcurrentRuns = v;
    }

    public void setDriver(String v) {
        this.driver = v;
    }

    public void setReadiness(String v) {
        this.readiness = v;
    }

    public void setReadinessDetail(String v) {
        this.readinessDetail = v;
    }

    public void setNodes(String v) {
        this.nodes = v;
    }

    public void setLastTested(Date v) {
        this.lastTested = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
