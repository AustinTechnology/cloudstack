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

public class CephOtherPoolResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Primary storage pool ID")
    private String id;

    @SerializedName("name")
    @Param(description = "Primary storage pool name")
    private String name;

    @SerializedName("totalbytes")
    @Param(description = "Pool capacity")
    private Long totalBytes;

    @SerializedName("usedbytes")
    @Param(description = "Bytes used")
    private Long usedBytes;

    @SerializedName("allocatedbytes")
    @Param(description = "Bytes allocated (provisioned)")
    private Long allocatedBytes;

    public CephOtherPoolResponse() {
        setObjectName("storagepool");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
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

    public Long getUsedBytes() {
        return usedBytes;
    }

    public void setUsedBytes(Long usedBytes) {
        this.usedBytes = usedBytes;
    }

    public Long getAllocatedBytes() {
        return allocatedBytes;
    }

    public void setAllocatedBytes(Long allocatedBytes) {
        this.allocatedBytes = allocatedBytes;
    }
}
