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
package org.apache.cloudstack.siteconnection.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionPlanResponse extends BaseResponse {
    @SerializedName("ref")
    @Param(description = "Plan reference to pass to changeSiteConnectionPlan")
    private String ref;

    @SerializedName("name")
    @Param(description = "Plan name")
    private String name;

    @SerializedName("speeddown")
    @Param(description = "Download speed in Mbps")
    private Integer speedDown;

    @SerializedName("speedup")
    @Param(description = "Upload speed in Mbps")
    private Integer speedUp;

    @SerializedName("monthlycostcents")
    @Param(description = "Carrier monthly cost in cents, including GST")
    private Integer monthlyCostCents;

    @SerializedName("immediate")
    @Param(description = "Whether the change can apply immediately")
    private Boolean immediate;

    @SerializedName("warning")
    @Param(description = "Carrier warning for this plan")
    private String warning;

    @SerializedName("effective")
    @Param(description = "Date a pending change takes effect")
    private String effective;

    public SiteConnectionPlanResponse() {
        setObjectName("plan");
    }

    public void setRef(String ref) {
        this.ref = ref;
    }

    public String getRef() {
        return ref;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public void setSpeedDown(Integer speedDown) {
        this.speedDown = speedDown;
    }

    public Integer getSpeedDown() {
        return speedDown;
    }

    public void setSpeedUp(Integer speedUp) {
        this.speedUp = speedUp;
    }

    public Integer getSpeedUp() {
        return speedUp;
    }

    public void setMonthlyCostCents(Integer monthlyCostCents) {
        this.monthlyCostCents = monthlyCostCents;
    }

    public Integer getMonthlyCostCents() {
        return monthlyCostCents;
    }

    public void setImmediate(Boolean immediate) {
        this.immediate = immediate;
    }

    public Boolean getImmediate() {
        return immediate;
    }

    public void setEffective(String effective) {
        this.effective = effective;
    }

    public String getEffective() {
        return effective;
    }

    public void setWarning(String warning) {
        this.warning = warning;
    }

    public String getWarning() {
        return warning;
    }
}
