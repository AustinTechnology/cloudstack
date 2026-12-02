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
package org.apache.cloudstack.licensing.billing.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** One stored bill snapshot row (DESIGN 9.2) */
public class SplaBillSnapshotResponse extends BaseResponse {
    @SerializedName("snapshotkey")
    @Param(description = "The key HaloPSA holds for this selection")
    private String snapshotKey;

    @SerializedName("period")
    @Param(description = "Period key")
    private String period;

    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("meterkey")
    @Param(description = "Meter key")
    private String meterKey;

    @SerializedName("quantity")
    @Param(description = "Quantity after the meter divisor, rounded up")
    private String quantity;

    @SerializedName("rawquantity")
    @Param(description = "Period quantity before the divisor")
    private String rawQuantity;

    @SerializedName("state")
    @Param(description = "previewed, applied or superseded")
    private String state;

    @SerializedName("created")
    @Param(description = "When the snapshot was read")
    private java.util.Date created;

    @SerializedName("applied")
    @Param(description = "When HaloPSA applied it")
    private java.util.Date applied;

    @SerializedName("runuuid")
    @Param(description = "HaloPSA run that applied it")
    private String runUuid;

    public SplaBillSnapshotResponse() {
        setObjectName("splabillsnapshot");
    }

    public void setSnapshotKey(String v) {
        this.snapshotKey = v;
    }

    public void setPeriod(String v) {
        this.period = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setMeterKey(String v) {
        this.meterKey = v;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public void setRawQuantity(String v) {
        this.rawQuantity = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setCreated(java.util.Date v) {
        this.created = v;
    }

    public void setApplied(java.util.Date v) {
        this.applied = v;
    }

    public void setRunUuid(String v) {
        this.runUuid = v;
    }
}
