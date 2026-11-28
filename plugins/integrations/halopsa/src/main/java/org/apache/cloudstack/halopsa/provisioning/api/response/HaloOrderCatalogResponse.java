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
package org.apache.cloudstack.halopsa.provisioning.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One row of the order catalogue map. */
public class HaloOrderCatalogResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Id")
    private String id;

    @SerializedName("haloitemid")
    @Param(description = "Halo catalogue item id")
    private long haloItemId;

    @SerializedName("kind")
    @Param(description = "vm, network, vpc, public_ip or volume")
    private String kind;

    @SerializedName("zoneid")
    @Param(description = "Zone uuid")
    private String zoneId;

    @SerializedName("serviceofferingid")
    @Param(description = "Service offering uuid")
    private String serviceOfferingId;

    @SerializedName("diskofferingid")
    @Param(description = "Disk offering uuid")
    private String diskOfferingId;

    @SerializedName("templateid")
    @Param(description = "Template uuid")
    private String templateId;

    @SerializedName("networkofferingid")
    @Param(description = "Network offering uuid")
    private String networkOfferingId;

    @SerializedName("vpcofferingid")
    @Param(description = "VPC offering uuid")
    private String vpcOfferingId;

    @SerializedName("defaults")
    @Param(description = "Default key=value parameters as JSON")
    private String defaults;

    @SerializedName("enabled")
    @Param(description = "Used for new orders")
    private boolean enabled;

    @SerializedName("warnings")
    @Param(description = "Problems found when the row was checked against CloudStack")
    private String warnings;

    public HaloOrderCatalogResponse() {
        setObjectName("haloordercatalog");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public long getHaloItemId() {
        return haloItemId;
    }

    public void setHaloItemId(long haloItemId) {
        this.haloItemId = haloItemId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getZoneId() {
        return zoneId;
    }

    public void setZoneId(String zoneId) {
        this.zoneId = zoneId;
    }

    public String getServiceOfferingId() {
        return serviceOfferingId;
    }

    public void setServiceOfferingId(String serviceOfferingId) {
        this.serviceOfferingId = serviceOfferingId;
    }

    public String getDiskOfferingId() {
        return diskOfferingId;
    }

    public void setDiskOfferingId(String diskOfferingId) {
        this.diskOfferingId = diskOfferingId;
    }

    public String getTemplateId() {
        return templateId;
    }

    public void setTemplateId(String templateId) {
        this.templateId = templateId;
    }

    public String getNetworkOfferingId() {
        return networkOfferingId;
    }

    public void setNetworkOfferingId(String networkOfferingId) {
        this.networkOfferingId = networkOfferingId;
    }

    public String getVpcOfferingId() {
        return vpcOfferingId;
    }

    public void setVpcOfferingId(String vpcOfferingId) {
        this.vpcOfferingId = vpcOfferingId;
    }

    public String getDefaults() {
        return defaults;
    }

    public void setDefaults(String defaults) {
        this.defaults = defaults;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getWarnings() {
        return warnings;
    }

    public void setWarnings(String warnings) {
        this.warnings = warnings;
    }
}
