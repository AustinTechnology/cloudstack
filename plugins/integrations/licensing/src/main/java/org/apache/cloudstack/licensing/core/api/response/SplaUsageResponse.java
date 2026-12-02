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
package org.apache.cloudstack.licensing.core.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A day or a period total of one product for one domain (or Austin-level) */
public class SplaUsageResponse extends BaseResponse {
    @SerializedName("day")
    @Param(description = "GMT day (daily rows)")
    private String day;

    @SerializedName("period")
    @Param(description = "Period key (period rows)")
    private String period;

    @SerializedName("domainid")
    @Param(description = "Domain ID; empty for Austin-level rows")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Domain name")
    private String domainName;

    @SerializedName("productkey")
    @Param(description = "Product key")
    private String productKey;

    @SerializedName("productname")
    @Param(description = "Product name")
    private String productName;

    @SerializedName("version")
    @Param(description = "Product version")
    private Integer version;

    @SerializedName("basis")
    @Param(description = "Period basis applied")
    private String basis;

    @SerializedName("quantity")
    @Param(description = "Quantity")
    private String quantity;

    @SerializedName("reportqty")
    @Param(description = "Quantity after report exemptions")
    private String reportQty;

    @SerializedName("billqty")
    @Param(description = "Quantity after billing exemptions")
    private String billQty;

    @SerializedName("units")
    @Param(description = "Units counted")
    private Integer units;

    @SerializedName("exceptions")
    @Param(description = "What the evaluator could not know")
    private String exceptions;

    public SplaUsageResponse() {
        setObjectName("splausage");
    }

    public void setDay(String v) {
        this.day = v;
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

    public void setProductKey(String v) {
        this.productKey = v;
    }

    public void setProductName(String v) {
        this.productName = v;
    }

    public void setVersion(Integer v) {
        this.version = v;
    }

    public void setBasis(String v) {
        this.basis = v;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public void setReportQty(String v) {
        this.reportQty = v;
    }

    public void setBillQty(String v) {
        this.billQty = v;
    }

    public void setUnits(Integer v) {
        this.units = v;
    }

    public void setExceptions(String v) {
        this.exceptions = v;
    }
}
