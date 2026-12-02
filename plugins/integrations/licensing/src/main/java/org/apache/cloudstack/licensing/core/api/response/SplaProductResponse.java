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

/** A licence product version (the catalogue) */
public class SplaProductResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of this product version")
    private String id;

    @SerializedName("productkey")
    @Param(description = "Product key, for example win.vm.core2")
    private String productKey;

    @SerializedName("version")
    @Param(description = "Version number")
    private Integer version;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("family")
    @Param(description = "windows, sql, rds, office or app")
    private String family;

    @SerializedName("splapartnumber")
    @Param(description = "Reseller part number for the export")
    private String splaPartNumber;

    @SerializedName("spladescription")
    @Param(description = "Reseller description for the export")
    private String splaDescription;

    @SerializedName("unit")
    @Param(description = "core, user, processor or vm")
    private String unit;

    @SerializedName("basis")
    @Param(description = "vm_vcpu, host_core, user_count or declared_qty")
    private String basis;

    @SerializedName("assignscope")
    @Param(description = "How the product is assigned: os_class:<class>, vm, domain, directory")
    private String assignScope;

    @SerializedName("edition")
    @Param(description = "Windows host edition (std or dc)")
    private String edition;

    @SerializedName("minpervm")
    @Param(description = "Minimum per VM")
    private Integer minPerVm;

    @SerializedName("minperprocessor")
    @Param(description = "Minimum per processor")
    private Integer minPerProcessor;

    @SerializedName("minperhost")
    @Param(description = "Minimum per host")
    private Integer minPerHost;

    @SerializedName("packsize")
    @Param(description = "Pack size (quantities round up to it)")
    private Integer packSize;

    @SerializedName("osespersset")
    @Param(description = "OSEs per licence set")
    private Integer osesPerSet;

    @SerializedName("vmstatebasis")
    @Param(description = "allocated or running")
    private String vmStateBasis;

    @SerializedName("dayweighting")
    @Param(description = "none or hours")
    private String dayWeighting;

    @SerializedName("reportbasis")
    @Param(description = "any_day, last_day, peak or average")
    private String reportBasis;

    @SerializedName("billingbasis")
    @Param(description = "any_day, last_day, peak or average")
    private String billingBasis;

    @SerializedName("implieskey")
    @Param(description = "Product whose quantity is at least this one")
    private String impliesKey;

    @SerializedName("reportable")
    @Param(description = "Counted in the SPLA report")
    private Boolean reportable;

    @SerializedName("billable")
    @Param(description = "Fed to Halo billing")
    private Boolean billable;

    @SerializedName("meterkey")
    @Param(description = "Halo meter key")
    private String meterKey;

    @SerializedName("meterdivisor")
    @Param(description = "Divisor applied to the meter quantity")
    private Integer meterDivisor;

    @SerializedName("validfrom")
    @Param(description = "First GMT day in force")
    private String validFrom;

    @SerializedName("validto")
    @Param(description = "First GMT day no longer in force")
    private String validTo;

    @SerializedName("state")
    @Param(description = "active or retired")
    private String state;

    @SerializedName("latest")
    @Param(description = "This is the latest version of the key")
    private Boolean latest;

    @SerializedName("frozen")
    @Param(description = "Used by a final report or applied bill: cannot be edited")
    private Boolean frozen;

    public SplaProductResponse() {
        setObjectName("splaproduct");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setProductKey(String v) {
        this.productKey = v;
    }

    public void setVersion(Integer v) {
        this.version = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setFamily(String v) {
        this.family = v;
    }

    public void setSplaPartNumber(String v) {
        this.splaPartNumber = v;
    }

    public void setSplaDescription(String v) {
        this.splaDescription = v;
    }

    public void setUnit(String v) {
        this.unit = v;
    }

    public void setBasis(String v) {
        this.basis = v;
    }

    public void setAssignScope(String v) {
        this.assignScope = v;
    }

    public void setEdition(String v) {
        this.edition = v;
    }

    public void setMinPerVm(Integer v) {
        this.minPerVm = v;
    }

    public void setMinPerProcessor(Integer v) {
        this.minPerProcessor = v;
    }

    public void setMinPerHost(Integer v) {
        this.minPerHost = v;
    }

    public void setPackSize(Integer v) {
        this.packSize = v;
    }

    public void setOsesPerSet(Integer v) {
        this.osesPerSet = v;
    }

    public void setVmStateBasis(String v) {
        this.vmStateBasis = v;
    }

    public void setDayWeighting(String v) {
        this.dayWeighting = v;
    }

    public void setReportBasis(String v) {
        this.reportBasis = v;
    }

    public void setBillingBasis(String v) {
        this.billingBasis = v;
    }

    public void setImpliesKey(String v) {
        this.impliesKey = v;
    }

    public void setReportable(Boolean v) {
        this.reportable = v;
    }

    public void setBillable(Boolean v) {
        this.billable = v;
    }

    public void setMeterKey(String v) {
        this.meterKey = v;
    }

    public void setMeterDivisor(Integer v) {
        this.meterDivisor = v;
    }

    public void setValidFrom(String v) {
        this.validFrom = v;
    }

    public void setValidTo(String v) {
        this.validTo = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setLatest(Boolean v) {
        this.latest = v;
    }

    public void setFrozen(Boolean v) {
        this.frozen = v;
    }
}
