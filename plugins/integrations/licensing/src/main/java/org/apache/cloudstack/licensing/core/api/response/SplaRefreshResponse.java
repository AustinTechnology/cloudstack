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

/** Outcome of refreshSplaUsage */
public class SplaRefreshResponse extends BaseResponse {
    @SerializedName("day")
    @Param(description = "GMT day evaluated")
    private String day;

    @SerializedName("vms")
    @Param(description = "VMs on the day")
    private Integer vms;

    @SerializedName("units")
    @Param(description = "Unit rows written")
    private Integer units;

    @SerializedName("exceptions")
    @Param(description = "Exceptions recorded")
    private Integer exceptions;

    @SerializedName("gapfilled")
    @Param(description = "The day had no samples and was completed from the previous day")
    private Boolean gapFilled;

    public SplaRefreshResponse() {
        setObjectName("splarefresh");
    }

    public void setDay(String v) {
        this.day = v;
    }

    public void setVms(Integer v) {
        this.vms = v;
    }

    public void setUnits(Integer v) {
        this.units = v;
    }

    public void setExceptions(Integer v) {
        this.exceptions = v;
    }

    public void setGapFilled(Boolean v) {
        this.gapFilled = v;
    }
}
