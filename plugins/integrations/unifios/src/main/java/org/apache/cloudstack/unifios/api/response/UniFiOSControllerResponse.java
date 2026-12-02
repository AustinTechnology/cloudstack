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
package org.apache.cloudstack.unifios.api.response;

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A hosted UniFi OS Server console. */
public class UniFiOSControllerResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the controller")
    private String id;

    @SerializedName("name")
    @Param(description = "Name, which is also the DNS label")
    private String name;

    @SerializedName("hostname")
    @Param(description = "Public host name of the console")
    private String hostname;

    @SerializedName("informurl")
    @Param(description = "Inform URL for devices")
    private String informUrl;

    @SerializedName("weburl")
    @Param(description = "URL of the console")
    private String webUrl;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("accountid")
    @Param(description = "ID of the owning account")
    private String accountId;

    @SerializedName("account")
    @Param(description = "Name of the owning account")
    private String account;

    @SerializedName("offeringid")
    @Param(description = "ID of the size offering")
    private String offeringId;

    @SerializedName("offeringname")
    @Param(description = "Name of the size offering")
    private String offeringName;

    @SerializedName("status")
    @Param(description = "Status: Creating, Starting, Running, Updating, Setup required, Degraded, Error, Stopped or Deleting")
    private String status;

    @SerializedName("statusdetail")
    @Param(description = "Why the controller has this status")
    private String statusDetail;

    @SerializedName("state")
    @Param(description = "Lifecycle state: creating, active, deleting, retained, purging, purged or error")
    private String state;

    @SerializedName("version")
    @Param(description = "UniFi OS Server version")
    private String version;

    @SerializedName("networkversion")
    @Param(description = "UniFi Network application version")
    private String networkVersion;

    @SerializedName("updatestatus")
    @Param(description = "State of an in-app update")
    private String updateStatus;

    @SerializedName("stunport")
    @Param(description = "UDP STUN port of this console")
    private Integer stunPort;

    @SerializedName("setupmode")
    @Param(description = "How the console was set up: new, restore_unf or restore_unifi")
    private String setupMode;

    @SerializedName("setupstate")
    @Param(description = "Setup progress: pending, running, completed or failed")
    private String setupState;

    @SerializedName("restoreprogress")
    @Param(description = "Backup restore progress, 0-100")
    private Integer restoreProgress;

    @SerializedName("created")
    @Param(description = "When the controller was created")
    private Date created;

    @SerializedName("createdby")
    @Param(description = "User who created it")
    private String createdBy;

    @SerializedName("clusterid")
    @Param(description = "ID of the UniFi OS cluster (root admin only)")
    private String clusterId;

    @SerializedName("clustername")
    @Param(description = "Name of the UniFi OS cluster (root admin only)")
    private String clusterName;

    @SerializedName("nodename")
    @Param(description = "Kubernetes node running the pod (root admin only)")
    private String nodeName;

    @SerializedName("uosuuid")
    @Param(description = "UOS_UUID of the console (root admin only)")
    private String uosUuid;

    @SerializedName("published")
    @Param(description = "Whether the host name is published on the ingress (root admin only)")
    private Boolean published;

    @SerializedName("purgeafter")
    @Param(description = "When a deleted controller is purged (root admin only)")
    private Date purgeAfter;

    @SerializedName("billingmapped")
    @Param(description = "Whether the owning domain is linked to a HaloPSA client (root admin only)")
    private Boolean billingMapped;

    public UniFiOSControllerResponse() {
        setObjectName("unifioscontroller");
    }

    public String getId() {
        return id;
    }

    public void setId(String v) {
        this.id = v;
    }

    public String getName() {
        return name;
    }

    public void setName(String v) {
        this.name = v;
    }

    public String getHostname() {
        return hostname;
    }

    public void setHostname(String v) {
        this.hostname = v;
    }

    public String getInformUrl() {
        return informUrl;
    }

    public void setInformUrl(String v) {
        this.informUrl = v;
    }

    public String getWebUrl() {
        return webUrl;
    }

    public void setWebUrl(String v) {
        this.webUrl = v;
    }

    public String getDomainId() {
        return domainId;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public String getDomain() {
        return domain;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String v) {
        this.accountId = v;
    }

    public String getAccount() {
        return account;
    }

    public void setAccount(String v) {
        this.account = v;
    }

    public String getOfferingId() {
        return offeringId;
    }

    public void setOfferingId(String v) {
        this.offeringId = v;
    }

    public String getOfferingName() {
        return offeringName;
    }

    public void setOfferingName(String v) {
        this.offeringName = v;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String v) {
        this.status = v;
    }

    public String getStatusDetail() {
        return statusDetail;
    }

    public void setStatusDetail(String v) {
        this.statusDetail = v;
    }

    public String getState() {
        return state;
    }

    public void setState(String v) {
        this.state = v;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String v) {
        this.version = v;
    }

    public String getNetworkVersion() {
        return networkVersion;
    }

    public void setNetworkVersion(String v) {
        this.networkVersion = v;
    }

    public String getUpdateStatus() {
        return updateStatus;
    }

    public void setUpdateStatus(String v) {
        this.updateStatus = v;
    }

    public Integer getStunPort() {
        return stunPort;
    }

    public void setStunPort(Integer v) {
        this.stunPort = v;
    }

    public String getSetupMode() {
        return setupMode;
    }

    public void setSetupMode(String v) {
        this.setupMode = v;
    }

    public String getSetupState() {
        return setupState;
    }

    public void setSetupState(String v) {
        this.setupState = v;
    }

    public Integer getRestoreProgress() {
        return restoreProgress;
    }

    public void setRestoreProgress(Integer v) {
        this.restoreProgress = v;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date v) {
        this.created = v;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String v) {
        this.createdBy = v;
    }

    public String getClusterId() {
        return clusterId;
    }

    public void setClusterId(String v) {
        this.clusterId = v;
    }

    public String getClusterName() {
        return clusterName;
    }

    public void setClusterName(String v) {
        this.clusterName = v;
    }

    public String getNodeName() {
        return nodeName;
    }

    public void setNodeName(String v) {
        this.nodeName = v;
    }

    public String getUosUuid() {
        return uosUuid;
    }

    public void setUosUuid(String v) {
        this.uosUuid = v;
    }

    public Boolean getPublished() {
        return published;
    }

    public void setPublished(Boolean v) {
        this.published = v;
    }

    public Date getPurgeAfter() {
        return purgeAfter;
    }

    public void setPurgeAfter(Date v) {
        this.purgeAfter = v;
    }

    public Boolean getBillingMapped() {
        return billingMapped;
    }

    public void setBillingMapped(Boolean v) {
        this.billingMapped = v;
    }
}
