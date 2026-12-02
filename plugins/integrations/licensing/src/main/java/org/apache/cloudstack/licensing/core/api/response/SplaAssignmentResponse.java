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
package org.apache.cloudstack.licensing.core.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A dated declaration, exemption or directory-count override */
public class SplaAssignmentResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID")
    private String id;

    @SerializedName("productkey")
    @Param(description = "Product key")
    private String productKey;

    @SerializedName("scope")
    @Param(description = "vm or domain")
    private String scope;

    @SerializedName("vmid")
    @Param(description = "VM ID")
    private String vmId;

    @SerializedName("vmname")
    @Param(description = "VM name")
    private String vmName;

    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("quantity")
    @Param(description = "Declared quantity")
    private String quantity;

    @SerializedName("report")
    @Param(description = "Counts in the SPLA report")
    private Boolean report;

    @SerializedName("bill")
    @Param(description = "Fed to billing")
    private Boolean bill;

    @SerializedName("reason")
    @Param(description = "declared, byol_lm, byol_fvb, bundled, internal, eval or other")
    private String reason;

    @SerializedName("agreementref")
    @Param(description = "Agreement reference")
    private String agreementRef;

    @SerializedName("saenddate")
    @Param(description = "Software Assurance end day")
    private String saEndDate;

    @SerializedName("note")
    @Param(description = "Note")
    private String note;

    @SerializedName("validfrom")
    @Param(description = "First GMT day")
    private String validFrom;

    @SerializedName("validto")
    @Param(description = "First GMT day it no longer applies")
    private String validTo;

    @SerializedName("createdby")
    @Param(description = "Who created it")
    private String createdBy;

    public SplaAssignmentResponse() {
        setObjectName("splaassignment");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setProductKey(String v) {
        this.productKey = v;
    }

    public void setScope(String v) {
        this.scope = v;
    }

    public void setVmId(String v) {
        this.vmId = v;
    }

    public void setVmName(String v) {
        this.vmName = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public void setReport(Boolean v) {
        this.report = v;
    }

    public void setBill(Boolean v) {
        this.bill = v;
    }

    public void setReason(String v) {
        this.reason = v;
    }

    public void setAgreementRef(String v) {
        this.agreementRef = v;
    }

    public void setSaEndDate(String v) {
        this.saEndDate = v;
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

    public void setCreatedBy(String v) {
        this.createdBy = v;
    }
}
