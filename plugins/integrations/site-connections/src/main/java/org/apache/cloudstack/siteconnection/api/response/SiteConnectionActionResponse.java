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

public class SiteConnectionActionResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Action ID to pass to runSiteConnectionTest or resetSiteConnection")
    private String id;

    @SerializedName("name")
    @Param(description = "Carrier name of the action")
    private String name;

    @SerializedName("description")
    @Param(description = "What the action does")
    private String description;

    @SerializedName("disruptive")
    @Param(description = "True when it interrupts the service; run it with resetSiteConnection")
    private Boolean disruptive;

    public SiteConnectionActionResponse() {
        setObjectName("siteconnectionaction");
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }

    public void setDisruptive(Boolean disruptive) {
        this.disruptive = disruptive;
    }

    public Boolean getDisruptive() {
        return disruptive;
    }
}
