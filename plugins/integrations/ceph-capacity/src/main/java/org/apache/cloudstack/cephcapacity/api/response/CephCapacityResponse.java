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

import java.util.Date;
import java.util.List;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class CephCapacityResponse extends BaseResponse {
    @SerializedName("zoneid")
    @Param(description = "Zone ID")
    private String zoneId;

    @SerializedName("zonename")
    @Param(description = "Zone name")
    private String zoneName;

    @SerializedName("collected")
    @Param(description = "When the Ceph figures were read")
    private Date collected;

    @SerializedName("source")
    @Param(description = "Mgr URLs the figures came from")
    private String source;

    @SerializedName("error")
    @Param(description = "Last collection error, if the last read failed")
    private String error;

    @SerializedName("deviceclass")
    @Param(description = "Ceph device classes", responseObject = CephDeviceClassResponse.class)
    private List<CephDeviceClassResponse> deviceClasses;

    @SerializedName("otherpool")
    @Param(description = "Primary storage pools that are not on Ceph", responseObject = CephOtherPoolResponse.class)
    private List<CephOtherPoolResponse> otherPools;

    @SerializedName("unmappedpools")
    @Param(description = "CloudStack RBD pools whose Ceph pool was not found, comma separated")
    private String unmappedPools;

    @SerializedName("unclassifiedrawbytes")
    @Param(description = "Raw bytes used by Ceph pools whose CRUSH rule spans device classes")
    private Long unclassifiedRawBytes;

    public CephCapacityResponse() {
        setObjectName("cephcapacity");
    }

    public String getZoneId() {
        return zoneId;
    }

    public void setZoneId(String zoneId) {
        this.zoneId = zoneId;
    }

    public String getZoneName() {
        return zoneName;
    }

    public void setZoneName(String zoneName) {
        this.zoneName = zoneName;
    }

    public Date getCollected() {
        return collected;
    }

    public void setCollected(Date collected) {
        this.collected = collected;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public List<CephDeviceClassResponse> getDeviceClasses() {
        return deviceClasses;
    }

    public void setDeviceClasses(List<CephDeviceClassResponse> deviceClasses) {
        this.deviceClasses = deviceClasses;
    }

    public List<CephOtherPoolResponse> getOtherPools() {
        return otherPools;
    }

    public void setOtherPools(List<CephOtherPoolResponse> otherPools) {
        this.otherPools = otherPools;
    }

    public String getUnmappedPools() {
        return unmappedPools;
    }

    public void setUnmappedPools(String unmappedPools) {
        this.unmappedPools = unmappedPools;
    }

    public Long getUnclassifiedRawBytes() {
        return unclassifiedRawBytes;
    }

    public void setUnclassifiedRawBytes(Long unclassifiedRawBytes) {
        this.unclassifiedRawBytes = unclassifiedRawBytes;
    }
}
