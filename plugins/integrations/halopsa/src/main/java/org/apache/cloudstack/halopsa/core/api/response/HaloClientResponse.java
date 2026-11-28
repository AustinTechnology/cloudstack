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
package org.apache.cloudstack.halopsa.core.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloClientResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Halo client id")
    private Long id;

    @SerializedName("name")
    @Param(description = "Halo client name (snapshot)")
    private String name;

    @SerializedName("inactive")
    @Param(description = "Whether the client is inactive in Halo")
    private Boolean inactive;

    @SerializedName("toplevelid")
    @Param(description = "Top-level client id")
    private Long topLevelId;

    @SerializedName("refreshed")
    @Param(description = "When the cache row was refreshed")
    private Date refreshed;

    public HaloClientResponse() {
        setObjectName("haloclient");
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Boolean getInactive() {
        return inactive;
    }

    public void setInactive(Boolean inactive) {
        this.inactive = inactive;
    }

    public Long getTopLevelId() {
        return topLevelId;
    }

    public void setTopLevelId(Long topLevelId) {
        this.topLevelId = topLevelId;
    }

    public Date getRefreshed() {
        return refreshed;
    }

    public void setRefreshed(Date refreshed) {
        this.refreshed = refreshed;
    }
}
