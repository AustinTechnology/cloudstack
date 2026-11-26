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

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionSampleResponse extends BaseResponse {
    @SerializedName("metric")
    @Param(description = "Metric name, e.g. ping_rtt_ms, sync_down, snr_down")
    private String metric;

    @SerializedName("timestamp")
    @Param(description = "Sample time")
    private Date timestamp;

    @SerializedName("value")
    @Param(description = "Value")
    private Double value;

    public SiteConnectionSampleResponse() {
        setObjectName("sample");
    }

    public void setMetric(String metric) {
        this.metric = metric;
    }

    public void setTimestamp(Date timestamp) {
        this.timestamp = timestamp;
    }

    public void setValue(Double value) {
        this.value = value;
    }
}
