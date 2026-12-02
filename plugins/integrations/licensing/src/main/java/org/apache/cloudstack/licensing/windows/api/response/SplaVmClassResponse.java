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
package org.apache.cloudstack.licensing.windows.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** Result of setting or clearing a VM OS class override */
public class SplaVmClassResponse extends BaseResponse {
    @SerializedName("vmid")
    @Param(description = "VM ID")
    private String vmId;

    @SerializedName("vmname")
    @Param(description = "VM name")
    private String vmName;

    @SerializedName("osclass")
    @Param(description = "The override class, empty when cleared")
    private String osClass;

    @SerializedName("reason")
    @Param(description = "Reason")
    private String reason;

    @SerializedName("validfrom")
    @Param(description = "First GMT day")
    private String validFrom;

    @SerializedName("validto")
    @Param(description = "First GMT day it no longer applies")
    private String validTo;

    @SerializedName("cleared")
    @Param(description = "True when the override was cleared")
    private Boolean cleared;

    @SerializedName("reclassifieddays")
    @Param(description = "Stored days whose OS class was rewritten")
    private Integer reclassifiedDays;

    @SerializedName("reevaluateddays")
    @Param(description = "Days evaluated again")
    private Integer reevaluatedDays;

    @SerializedName("skippeddays")
    @Param(description = "Days older than the re-evaluation cap that keep their numbers until refreshSplaUsage day=")
    private Integer skippedDays;

    public SplaVmClassResponse() {
        setObjectName("splavmclass");
    }

    public void setVmId(String v) {
        this.vmId = v;
    }

    public void setVmName(String v) {
        this.vmName = v;
    }

    public void setOsClass(String v) {
        this.osClass = v;
    }

    public void setReason(String v) {
        this.reason = v;
    }

    public void setValidFrom(String v) {
        this.validFrom = v;
    }

    public void setValidTo(String v) {
        this.validTo = v;
    }

    public void setCleared(Boolean v) {
        this.cleared = v;
    }

    public void setReclassifiedDays(Integer v) {
        this.reclassifiedDays = v;
    }

    public void setReevaluatedDays(Integer v) {
        this.reevaluatedDays = v;
    }

    public void setSkippedDays(Integer v) {
        this.skippedDays = v;
    }

}
