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

/** One stored read of one directory source on one GMT day */
public class SplaUserCountResponse extends BaseResponse {
    @SerializedName("sourceid")
    @Param(description = "ID of the source")
    private String sourceId;

    @SerializedName("domainid")
    @Param(description = "ID of the domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Path of the domain")
    private String domain;

    @SerializedName("day")
    @Param(description = "GMT day")
    private String day;

    @SerializedName("readat")
    @Param(description = "Time of the read")
    private String readAt;

    @SerializedName("status")
    @Param(description = "ok or failed")
    private String status;

    @SerializedName("count")
    @Param(description = "Enabled member-type users; empty for a failed read")
    private Long count;

    @SerializedName("errorclass")
    @Param(description = "HTTP status and Graph error code of a failed read")
    private String errorClass;

    public SplaUserCountResponse() {
        setObjectName("splausercount");
    }

    public void setSourceId(String v) {
        this.sourceId = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setDay(String v) {
        this.day = v;
    }

    public void setReadAt(String v) {
        this.readAt = v;
    }

    public void setStatus(String v) {
        this.status = v;
    }

    public void setCount(Long v) {
        this.count = v;
    }

    public void setErrorClass(String v) {
        this.errorClass = v;
    }

    public String getSourceId() {
        return sourceId;
    }

    public String getDomainId() {
        return domainId;
    }

    public String getDomain() {
        return domain;
    }

    public String getDay() {
        return day;
    }

    public String getReadAt() {
        return readAt;
    }

    public String getStatus() {
        return status;
    }

    public Long getCount() {
        return count;
    }

    public String getErrorClass() {
        return errorClass;
    }
}
