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
package org.apache.cloudstack.licensing.windows.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A host with its physical-core profile and Windows position */
public class SplaHostResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Host ID")
    private String id;

    @SerializedName("name")
    @Param(description = "Host name")
    private String name;

    @SerializedName("cluster")
    @Param(description = "Cluster name")
    private String cluster;

    @SerializedName("hypervisor")
    @Param(description = "Hypervisor type")
    private String hypervisor;

    @SerializedName("state")
    @Param(description = "Host state")
    private String state;

    @SerializedName("profileid")
    @Param(description = "ID of the profile in force")
    private String profileId;

    @SerializedName("sockets")
    @Param(description = "Physical sockets")
    private Integer sockets;

    @SerializedName("corespersocket")
    @Param(description = "Physical cores per socket")
    private Integer coresPerSocket;

    @SerializedName("cores")
    @Param(description = "Physical cores in the host")
    private Integer cores;

    @SerializedName("edition")
    @Param(description = "none, std or dc")
    private String edition;

    @SerializedName("note")
    @Param(description = "Note")
    private String note;

    @SerializedName("validfrom")
    @Param(description = "First GMT day of the profile")
    private String validFrom;

    @SerializedName("validto")
    @Param(description = "First GMT day it no longer applies")
    private String validTo;

    @SerializedName("suggestedsockets")
    @Param(description = "Sockets from the shipped seed, for a host with no profile")
    private Integer suggestedSockets;

    @SerializedName("suggestedcorespersocket")
    @Param(description = "Cores per socket from the shipped seed")
    private Integer suggestedCoresPerSocket;

    @SerializedName("suggestededition")
    @Param(description = "Edition from the shipped seed")
    private String suggestedEdition;

    @SerializedName("suggestedsource")
    @Param(description = "Where the seed values were read")
    private String suggestedSource;

    @SerializedName("windowsvms")
    @Param(description = "Windows Server VMs sampled on the host on the position day")
    private Integer windowsVms;

    @SerializedName("positionday")
    @Param(description = "The GMT day of windowsvms and position")
    private String positionDay;

    @SerializedName("position")
    @Param(description = "Host-core quantity per product on the position day")
    private String position;

    @SerializedName("reevaluateddays")
    @Param(description = "Days evaluated again after an update")
    private Integer reevaluatedDays;

    @SerializedName("skippeddays")
    @Param(description = "Days older than the re-evaluation cap that keep their numbers until refreshSplaUsage day=")
    private Integer skippedDays;

    public SplaHostResponse() {
        setObjectName("splahost");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setCluster(String v) {
        this.cluster = v;
    }

    public void setHypervisor(String v) {
        this.hypervisor = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setProfileId(String v) {
        this.profileId = v;
    }

    public void setSockets(Integer v) {
        this.sockets = v;
    }

    public void setCoresPerSocket(Integer v) {
        this.coresPerSocket = v;
    }

    public void setCores(Integer v) {
        this.cores = v;
    }

    public void setEdition(String v) {
        this.edition = v;
    }

    public void setNote(String v) {
        this.note = v;
    }

    public void setValidFrom(String v) {
        this.validFrom = v;
    }

    public void setValidTo(String v) {
        this.validTo = v;
    }

    public void setSuggestedSockets(Integer v) {
        this.suggestedSockets = v;
    }

    public void setSuggestedCoresPerSocket(Integer v) {
        this.suggestedCoresPerSocket = v;
    }

    public void setSuggestedEdition(String v) {
        this.suggestedEdition = v;
    }

    public void setSuggestedSource(String v) {
        this.suggestedSource = v;
    }

    public void setWindowsVms(Integer v) {
        this.windowsVms = v;
    }

    public void setPositionDay(String v) {
        this.positionDay = v;
    }

    public void setPosition(String v) {
        this.position = v;
    }

    public void setReevaluatedDays(Integer v) {
        this.reevaluatedDays = v;
    }

    public void setSkippedDays(Integer v) {
        this.skippedDays = v;
    }

}
