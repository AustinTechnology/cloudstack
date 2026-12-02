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
package org.apache.cloudstack.licensing.report.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A correction recorded for the next report */
public class SplaAdjustmentResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the adjustment")
    private String id;

    @SerializedName("period")
    @Param(description = "Period whose report carries the adjustment")
    private String period;

    @SerializedName("adjustsperiod")
    @Param(description = "Final period being corrected")
    private String adjustsperiod;

    @SerializedName("productkey")
    @Param(description = "Product key")
    private String productkey;

    @SerializedName("domainid")
    @Param(description = "Domain ID")
    private String domainid;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domain;

    @SerializedName("quantity")
    @Param(description = "Signed quantity")
    private String quantity;

    @SerializedName("reason")
    @Param(description = "Why")
    private String reason;

    @SerializedName("created")
    @Param(description = "When")
    private java.util.Date created;

    @SerializedName("createdby")
    @Param(description = "Who")
    private String createdby;

    public SplaAdjustmentResponse() {
        setObjectName("splaadjustment");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setPeriod(String v) {
        this.period = v;
    }

    public void setAdjustsperiod(String v) {
        this.adjustsperiod = v;
    }

    public void setProductkey(String v) {
        this.productkey = v;
    }

    public void setDomainid(String v) {
        this.domainid = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public void setReason(String v) {
        this.reason = v;
    }

    public void setCreated(java.util.Date v) {
        this.created = v;
    }

    public void setCreatedby(String v) {
        this.createdby = v;
    }
}
