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

/** A registered UniFi OS cluster. */
public class UniFiOSClusterResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the registration")
    private String id;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("kubernetesclusterid")
    @Param(description = "ID of the Kubernetes cluster")
    private String kubernetesClusterId;

    @SerializedName("kubernetesclustername")
    @Param(description = "Name of the Kubernetes cluster")
    private String kubernetesClusterName;

    @SerializedName("apiurl")
    @Param(description = "Kubernetes API endpoint")
    private String apiUrl;

    @SerializedName("ingressipaddress")
    @Param(description = "Public IP of the ingress")
    private String ingressIpAddress;

    @SerializedName("basedomain")
    @Param(description = "Domain the console host names live under")
    private String baseDomain;

    @SerializedName("stunportstart")
    @Param(description = "First STUN port")
    private Integer stunPortStart;

    @SerializedName("stunportend")
    @Param(description = "Last STUN port")
    private Integer stunPortEnd;

    @SerializedName("freestunports")
    @Param(description = "STUN ports still free")
    private Integer freeStunPorts;

    @SerializedName("placement")
    @Param(description = "enabled or disabled")
    private String placement;

    @SerializedName("health")
    @Param(description = "unknown, ok, degraded or unreachable")
    private String health;

    @SerializedName("healthdetail")
    @Param(description = "Why the cluster is not ok")
    private String healthDetail;

    @SerializedName("aclok")
    @Param(description = "Whether the tier ACL lets STUN in")
    private Boolean aclOk;

    @SerializedName("controllers")
    @Param(description = "Controllers on the cluster that are not purged")
    private Integer controllers;

    @SerializedName("nodepods")
    @Param(description = "Controllers per node, for example node-a: 2")
    private String nodePods;

    @SerializedName("lastreconcile")
    @Param(description = "When the cluster was last reconciled")
    private Date lastReconcile;

    public UniFiOSClusterResponse() {
        setObjectName("unifioscluster");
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

    public String getKubernetesClusterId() {
        return kubernetesClusterId;
    }

    public void setKubernetesClusterId(String v) {
        this.kubernetesClusterId = v;
    }

    public String getKubernetesClusterName() {
        return kubernetesClusterName;
    }

    public void setKubernetesClusterName(String v) {
        this.kubernetesClusterName = v;
    }

    public String getApiUrl() {
        return apiUrl;
    }

    public void setApiUrl(String v) {
        this.apiUrl = v;
    }

    public String getIngressIpAddress() {
        return ingressIpAddress;
    }

    public void setIngressIpAddress(String v) {
        this.ingressIpAddress = v;
    }

    public String getBaseDomain() {
        return baseDomain;
    }

    public void setBaseDomain(String v) {
        this.baseDomain = v;
    }

    public Integer getStunPortStart() {
        return stunPortStart;
    }

    public void setStunPortStart(Integer v) {
        this.stunPortStart = v;
    }

    public Integer getStunPortEnd() {
        return stunPortEnd;
    }

    public void setStunPortEnd(Integer v) {
        this.stunPortEnd = v;
    }

    public Integer getFreeStunPorts() {
        return freeStunPorts;
    }

    public void setFreeStunPorts(Integer v) {
        this.freeStunPorts = v;
    }

    public String getPlacement() {
        return placement;
    }

    public void setPlacement(String v) {
        this.placement = v;
    }

    public String getHealth() {
        return health;
    }

    public void setHealth(String v) {
        this.health = v;
    }

    public String getHealthDetail() {
        return healthDetail;
    }

    public void setHealthDetail(String v) {
        this.healthDetail = v;
    }

    public Boolean getAclOk() {
        return aclOk;
    }

    public void setAclOk(Boolean v) {
        this.aclOk = v;
    }

    public Integer getControllers() {
        return controllers;
    }

    public void setControllers(Integer v) {
        this.controllers = v;
    }

    public String getNodePods() {
        return nodePods;
    }

    public void setNodePods(String v) {
        this.nodePods = v;
    }

    public Date getLastReconcile() {
        return lastReconcile;
    }

    public void setLastReconcile(Date v) {
        this.lastReconcile = v;
    }
}
