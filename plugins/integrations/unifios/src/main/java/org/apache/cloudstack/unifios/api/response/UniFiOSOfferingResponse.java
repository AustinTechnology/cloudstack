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

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A size offering. */
public class UniFiOSOfferingResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the offering")
    private String id;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("displaytext")
    @Param(description = "Description")
    private String displayText;

    @SerializedName("meterkey")
    @Param(description = "Billing meter key")
    private String meterKey;

    @SerializedName("ramlimit")
    @Param(description = "RAM limit in MiB")
    private Integer ramLimit;

    @SerializedName("ramrequest")
    @Param(description = "RAM request in MiB")
    private Integer ramRequest;

    @SerializedName("cpulimit")
    @Param(description = "CPU limit in millicores")
    private Integer cpuLimit;

    @SerializedName("cpurequest")
    @Param(description = "CPU request in millicores")
    private Integer cpuRequest;

    @SerializedName("volumegb")
    @Param(description = "Data volume size in GiB")
    private Integer volumeGb;

    @SerializedName("pricemonthlyex")
    @Param(description = "Monthly price in AUD ex GST")
    private String priceMonthlyEx;

    @SerializedName("sortkey")
    @Param(description = "Sort order")
    private Integer sortKey;

    @SerializedName("active")
    @Param(description = "Whether it can be chosen")
    private Boolean active;

    @SerializedName("domainids")
    @Param(description = "Domains it is restricted to, comma separated (root admin only)")
    private String domainIds;

    @SerializedName("inuse")
    @Param(description = "Whether a controller uses it (root admin only)")
    private Boolean inUse;

    public UniFiOSOfferingResponse() {
        setObjectName("unifiosoffering");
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

    public String getDisplayText() {
        return displayText;
    }

    public void setDisplayText(String v) {
        this.displayText = v;
    }

    public String getMeterKey() {
        return meterKey;
    }

    public void setMeterKey(String v) {
        this.meterKey = v;
    }

    public Integer getRamLimit() {
        return ramLimit;
    }

    public void setRamLimit(Integer v) {
        this.ramLimit = v;
    }

    public Integer getRamRequest() {
        return ramRequest;
    }

    public void setRamRequest(Integer v) {
        this.ramRequest = v;
    }

    public Integer getCpuLimit() {
        return cpuLimit;
    }

    public void setCpuLimit(Integer v) {
        this.cpuLimit = v;
    }

    public Integer getCpuRequest() {
        return cpuRequest;
    }

    public void setCpuRequest(Integer v) {
        this.cpuRequest = v;
    }

    public Integer getVolumeGb() {
        return volumeGb;
    }

    public void setVolumeGb(Integer v) {
        this.volumeGb = v;
    }

    public String getPriceMonthlyEx() {
        return priceMonthlyEx;
    }

    public void setPriceMonthlyEx(String v) {
        this.priceMonthlyEx = v;
    }

    public Integer getSortKey() {
        return sortKey;
    }

    public void setSortKey(Integer v) {
        this.sortKey = v;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean v) {
        this.active = v;
    }

    public String getDomainIds() {
        return domainIds;
    }

    public void setDomainIds(String v) {
        this.domainIds = v;
    }

    public Boolean getInUse() {
        return inUse;
    }

    public void setInUse(Boolean v) {
        this.inUse = v;
    }
}
