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
package org.apache.cloudstack.cephcapacity.api.response;

import java.util.List;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class CephDeviceClassResponse extends BaseResponse {
    @SerializedName("name")
    @Param(description = "Ceph device class")
    private String name;

    @SerializedName("totalbytes")
    @Param(description = "Raw capacity of the device class")
    private Long totalBytes;

    @SerializedName("usedrawbytes")
    @Param(description = "Raw bytes used on the device class")
    private Long usedRawBytes;

    @SerializedName("committedbytes")
    @Param(description = "Raw bytes committed: CloudStack tiers plus other raw use on the class")
    private Long committedBytes;

    @SerializedName("otherrawbytes")
    @Param(description = "Raw bytes used by Ceph pools on the class that are not CloudStack data pools (RGW, CephFS, metadata pools)")
    private Long otherRawBytes;

    @SerializedName("tier")
    @Param(description = "CloudStack tiers on the device class", responseObject = CephTierResponse.class)
    private List<CephTierResponse> tiers;

    public CephDeviceClassResponse() {
        setObjectName("deviceclass");
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getTotalBytes() {
        return totalBytes;
    }

    public void setTotalBytes(Long totalBytes) {
        this.totalBytes = totalBytes;
    }

    public Long getUsedRawBytes() {
        return usedRawBytes;
    }

    public void setUsedRawBytes(Long usedRawBytes) {
        this.usedRawBytes = usedRawBytes;
    }

    public Long getCommittedBytes() {
        return committedBytes;
    }

    public void setCommittedBytes(Long committedBytes) {
        this.committedBytes = committedBytes;
    }

    public Long getOtherRawBytes() {
        return otherRawBytes;
    }

    public void setOtherRawBytes(Long otherRawBytes) {
        this.otherRawBytes = otherRawBytes;
    }

    public List<CephTierResponse> getTiers() {
        return tiers;
    }

    public void setTiers(List<CephTierResponse> tiers) {
        this.tiers = tiers;
    }
}
