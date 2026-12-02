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
package org.apache.cloudstack.licensing.directory.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** Outcome of a directory read on request */
public class SplaDirectoryRefreshResponse extends BaseResponse {
    @SerializedName("day")
    @Param(description = "GMT day read")
    private String day;

    @SerializedName("sources")
    @Param(description = "Sources read")
    private Integer sources;

    @SerializedName("ok")
    @Param(description = "Reads that succeeded")
    private Integer ok;

    @SerializedName("failed")
    @Param(description = "Reads that failed")
    private Integer failed;

    public SplaDirectoryRefreshResponse() {
        setObjectName("spladirectoryrefresh");
    }

    public void setDay(String v) {
        this.day = v;
    }

    public void setSources(Integer v) {
        this.sources = v;
    }

    public void setOk(Integer v) {
        this.ok = v;
    }

    public void setFailed(Integer v) {
        this.failed = v;
    }

    public String getDay() {
        return day;
    }

    public Integer getSources() {
        return sources;
    }

    public Integer getOk() {
        return ok;
    }

    public Integer getFailed() {
        return failed;
    }
}
