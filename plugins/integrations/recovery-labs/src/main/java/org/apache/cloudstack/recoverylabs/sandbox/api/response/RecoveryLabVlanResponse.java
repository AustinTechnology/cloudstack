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
package org.apache.cloudstack.recoverylabs.sandbox.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One lab VLAN of the plugin's pool and who holds it (DESIGN 6.1). */
public class RecoveryLabVlanResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the pool entry")
    private String id;

    @SerializedName("vlan")
    @Param(description = "The VLAN id")
    private Integer vlan;

    @SerializedName("state")
    @Param(description = "free, leased (a run holds it) or quarantined (a run's teardown failed and an admin must release it)")
    private String state;

    @SerializedName("runid")
    @Param(description = "ID of the run that holds the VLAN")
    private String runId;

    @SerializedName("verificationjobname")
    @Param(description = "Name of the verification job of that run")
    private String verificationJobName;

    @SerializedName("domain")
    @Param(description = "Name of the customer domain of that run")
    private String domain;

    @SerializedName("leased")
    @Param(description = "When the VLAN was leased")
    private Date leased;

    @SerializedName("quarantined")
    @Param(description = "When the VLAN was quarantined")
    private Date quarantined;

    @SerializedName("reason")
    @Param(description = "Why the VLAN is quarantined")
    private String reason;

    @SerializedName("created")
    @Param(description = "When the VLAN joined the pool")
    private Date created;

    public RecoveryLabVlanResponse() {
        setObjectName("recoverylabvlan");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setVlan(Integer v) {
        this.vlan = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setRunId(String v) {
        this.runId = v;
    }

    public void setVerificationJobName(String v) {
        this.verificationJobName = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setLeased(Date v) {
        this.leased = v;
    }

    public void setQuarantined(Date v) {
        this.quarantined = v;
    }

    public void setReason(String v) {
        this.reason = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
