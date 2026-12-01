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

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class CephTierResponse extends BaseResponse {
    @SerializedName("cephpool")
    @Param(description = "Ceph data pool")
    private String cephPool;

    @SerializedName("storagepools")
    @Param(description = "CloudStack primary storage pools on this Ceph pool, comma separated (External and KVM registrations of the same data pool)")
    private String storagePools;

    @SerializedName("provisionedbytes")
    @Param(description = "Bytes provisioned by CloudStack on this pool (allocated size, summed over its registrations)")
    private Long provisionedBytes;

    @SerializedName("storedbytes")
    @Param(description = "Bytes stored in the Ceph pool (before replication or erasure coding)")
    private Long storedBytes;

    @SerializedName("usedrawbytes")
    @Param(description = "Raw bytes the Ceph pool uses")
    private Long usedRawBytes;

    @SerializedName("maxavailbytes")
    @Param(description = "Ceph MAX AVAIL for the pool (shared by every pool on the device class)")
    private Long maxAvailBytes;

    @SerializedName("factor")
    @Param(description = "Raw overhead factor: replica count, or (k+m)/k for erasure coding")
    private Double factor;

    @SerializedName("committedbytes")
    @Param(description = "Raw bytes committed: provisioned x factor, or the raw bytes already used if larger")
    private Long committedBytes;

    public CephTierResponse() {
        setObjectName("tier");
    }

    public String getCephPool() {
        return cephPool;
    }

    public void setCephPool(String cephPool) {
        this.cephPool = cephPool;
    }

    public String getStoragePools() {
        return storagePools;
    }

    public void setStoragePools(String storagePools) {
        this.storagePools = storagePools;
    }

    public Long getProvisionedBytes() {
        return provisionedBytes;
    }

    public void setProvisionedBytes(Long provisionedBytes) {
        this.provisionedBytes = provisionedBytes;
    }

    public Long getStoredBytes() {
        return storedBytes;
    }

    public void setStoredBytes(Long storedBytes) {
        this.storedBytes = storedBytes;
    }

    public Long getUsedRawBytes() {
        return usedRawBytes;
    }

    public void setUsedRawBytes(Long usedRawBytes) {
        this.usedRawBytes = usedRawBytes;
    }

    public Long getMaxAvailBytes() {
        return maxAvailBytes;
    }

    public void setMaxAvailBytes(Long maxAvailBytes) {
        this.maxAvailBytes = maxAvailBytes;
    }

    public Double getFactor() {
        return factor;
    }

    public void setFactor(Double factor) {
        this.factor = factor;
    }

    public Long getCommittedBytes() {
        return committedBytes;
    }

    public void setCommittedBytes(Long committedBytes) {
        this.committedBytes = committedBytes;
    }
}
