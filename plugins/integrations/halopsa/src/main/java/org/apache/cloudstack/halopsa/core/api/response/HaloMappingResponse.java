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

public class HaloMappingResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the mapping row")
    private String id;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id (the stable customer key)")
    private Long haloClientId;

    @SerializedName("haloclientname")
    @Param(description = "Halo client name (snapshot for display)")
    private String haloClientName;

    @SerializedName("scope")
    @Param(description = "domain, project or resource")
    private String scope;

    @SerializedName("domainid")
    @Param(description = "Domain id")
    private String domainId;

    @SerializedName("domainpath")
    @Param(description = "Domain path")
    private String domainPath;

    @SerializedName("projectid")
    @Param(description = "Project id")
    private String projectId;

    @SerializedName("resourcetype")
    @Param(description = "Resource type for a resource mapping")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "Resource id for a resource mapping")
    private String resourceId;

    @SerializedName("serviceclass")
    @Param(description = "customer, managed-service or internal")
    private String serviceClass;

    @SerializedName("billable")
    @Param(description = "Whether usage is billed")
    private Boolean billable;

    @SerializedName("halositeid")
    @Param(description = "Pinned Halo site")
    private Long haloSiteId;

    @SerializedName("halorecurringinvoiceid")
    @Param(description = "Pinned Halo recurring invoice")
    private Long haloRecurringInvoiceId;

    @SerializedName("validfrom")
    @Param(description = "Start of the window (inclusive, UTC)")
    private Date validFrom;

    @SerializedName("validto")
    @Param(description = "End of the window (exclusive, UTC); empty while open")
    private Date validTo;

    @SerializedName("state")
    @Param(description = "current, ended, future or void")
    private String state;

    @SerializedName("voided")
    @Param(description = "Whether the row was voided")
    private Boolean voided;

    @SerializedName("voidedreason")
    @Param(description = "Why it was voided")
    private String voidedReason;

    @SerializedName("note")
    @Param(description = "Note")
    private String note;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    public HaloMappingResponse() {
        setObjectName("halocustomermapping");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public void setHaloClientId(Long haloClientId) {
        this.haloClientId = haloClientId;
    }

    public String getHaloClientName() {
        return haloClientName;
    }

    public void setHaloClientName(String haloClientName) {
        this.haloClientName = haloClientName;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getDomainId() {
        return domainId;
    }

    public void setDomainId(String domainId) {
        this.domainId = domainId;
    }

    public String getDomainPath() {
        return domainPath;
    }

    public void setDomainPath(String domainPath) {
        this.domainPath = domainPath;
    }

    public String getProjectId() {
        return projectId;
    }

    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String resourceType) {
        this.resourceType = resourceType;
    }

    public String getResourceId() {
        return resourceId;
    }

    public void setResourceId(String resourceId) {
        this.resourceId = resourceId;
    }

    public String getServiceClass() {
        return serviceClass;
    }

    public void setServiceClass(String serviceClass) {
        this.serviceClass = serviceClass;
    }

    public Boolean getBillable() {
        return billable;
    }

    public void setBillable(Boolean billable) {
        this.billable = billable;
    }

    public Long getHaloSiteId() {
        return haloSiteId;
    }

    public void setHaloSiteId(Long haloSiteId) {
        this.haloSiteId = haloSiteId;
    }

    public Long getHaloRecurringInvoiceId() {
        return haloRecurringInvoiceId;
    }

    public void setHaloRecurringInvoiceId(Long haloRecurringInvoiceId) {
        this.haloRecurringInvoiceId = haloRecurringInvoiceId;
    }

    public Date getValidFrom() {
        return validFrom;
    }

    public void setValidFrom(Date validFrom) {
        this.validFrom = validFrom;
    }

    public Date getValidTo() {
        return validTo;
    }

    public void setValidTo(Date validTo) {
        this.validTo = validTo;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public Boolean getVoided() {
        return voided;
    }

    public void setVoided(Boolean voided) {
        this.voided = voided;
    }

    public String getVoidedReason() {
        return voidedReason;
    }

    public void setVoidedReason(String voidedReason) {
        this.voidedReason = voidedReason;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date created) {
        this.created = created;
    }
}
