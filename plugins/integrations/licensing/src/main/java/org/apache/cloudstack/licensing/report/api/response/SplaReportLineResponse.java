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

/** One line of a SPLA report */
public class SplaReportLineResponse extends BaseResponse {
    @SerializedName("section")
    @Param(description = "total, customer, internal, austin_host, exempt or adjustment")
    private String section;

    @SerializedName("productkey")
    @Param(description = "Product key")
    private String productkey;

    @SerializedName("productversion")
    @Param(description = "Product version used")
    private Integer productversion;

    @SerializedName("productname")
    @Param(description = "Product name")
    private String productname;

    @SerializedName("partnumber")
    @Param(description = "Reseller part number")
    private String partnumber;

    @SerializedName("unit")
    @Param(description = "Unit")
    private String unit;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id when the domain is mapped")
    private Long haloclientid;

    @SerializedName("client")
    @Param(description = "Halo client name, or the domain name when unmapped")
    private String client;

    @SerializedName("domainids")
    @Param(description = "CloudStack domain ids behind the line")
    private String domainids;

    @SerializedName("quantity")
    @Param(description = "Reported quantity")
    private String quantity;

    @SerializedName("vmcount")
    @Param(description = "Units (VMs, hosts, assignments) behind the quantity")
    private Integer vmcount;

    @SerializedName("basisnote")
    @Param(description = "How the quantity was reached")
    private String basisnote;

    @SerializedName("adjustsperiod")
    @Param(description = "Original period of an adjustment")
    private String adjustsperiod;

    @SerializedName("detail")
    @Param(description = "Evidence of an exemption")
    private String detail;

    public SplaReportLineResponse() {
        setObjectName("splareportline");
    }

    public void setSection(String v) {
        this.section = v;
    }

    public void setProductkey(String v) {
        this.productkey = v;
    }

    public void setProductversion(Integer v) {
        this.productversion = v;
    }

    public void setProductname(String v) {
        this.productname = v;
    }

    public void setPartnumber(String v) {
        this.partnumber = v;
    }

    public void setUnit(String v) {
        this.unit = v;
    }

    public void setHaloclientid(Long v) {
        this.haloclientid = v;
    }

    public void setClient(String v) {
        this.client = v;
    }

    public void setDomainids(String v) {
        this.domainids = v;
    }

    public void setQuantity(String v) {
        this.quantity = v;
    }

    public void setVmcount(Integer v) {
        this.vmcount = v;
    }

    public void setBasisnote(String v) {
        this.basisnote = v;
    }

    public void setAdjustsperiod(String v) {
        this.adjustsperiod = v;
    }

    public void setDetail(String v) {
        this.detail = v;
    }
}
