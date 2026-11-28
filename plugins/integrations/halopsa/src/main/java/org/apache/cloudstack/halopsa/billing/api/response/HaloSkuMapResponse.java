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
package org.apache.cloudstack.halopsa.billing.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloSkuMapResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Id of the SKU map entry")
    private String id;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("haloitemid")
    @Param(description = "Halo catalogue item id")
    private Long haloItemId;

    @SerializedName("model")
    @Param(description = "subscription (quantity sync, in advance) or metered (average of the period)")
    private String model;

    @SerializedName("source")
    @Param(description = "CloudStack meter")
    private String source;

    @SerializedName("filter")
    @Param(description = "Filter JSON (offeringUuids, hypervisors, excludeSourceNat)")
    private String filter;

    @SerializedName("basis")
    @Param(description = "allocated or running")
    private String basis;

    @SerializedName("minpervm")
    @Param(description = "Minimum quantity per VM")
    private String minPerVm;

    @SerializedName("rounding")
    @Param(description = "ceil or round2")
    private String rounding;

    @SerializedName("enabled")
    @Param(description = "Whether the SKU is used by runs")
    private Boolean enabled;

    @SerializedName("validfrom")
    @Param(description = "Valid from (GMT)")
    private Date validFrom;

    @SerializedName("validto")
    @Param(description = "Valid to (GMT, exclusive)")
    private Date validTo;

    public HaloSkuMapResponse() {
        setObjectName("haloskumap");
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

    public Long getHaloItemId() {
        return haloItemId;
    }

    public void setHaloItemId(Long v) {
        this.haloItemId = v;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String v) {
        this.model = v;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String v) {
        this.source = v;
    }

    public String getFilter() {
        return filter;
    }

    public void setFilter(String v) {
        this.filter = v;
    }

    public String getBasis() {
        return basis;
    }

    public void setBasis(String v) {
        this.basis = v;
    }

    public String getMinPerVm() {
        return minPerVm;
    }

    public void setMinPerVm(String v) {
        this.minPerVm = v;
    }

    public String getRounding() {
        return rounding;
    }

    public void setRounding(String v) {
        this.rounding = v;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean v) {
        this.enabled = v;
    }

    public Date getValidFrom() {
        return validFrom;
    }

    public void setValidFrom(Date v) {
        this.validFrom = v;
    }

    public Date getValidTo() {
        return validTo;
    }

    public void setValidTo(Date v) {
        this.validTo = v;
    }
}
