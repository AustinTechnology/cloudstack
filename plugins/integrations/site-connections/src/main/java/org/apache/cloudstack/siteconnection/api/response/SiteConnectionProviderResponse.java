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

public class SiteConnectionProviderResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the carrier account")
    private String id;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("providertype")
    @Param(description = "Carrier type, e.g. carbon")
    private String providerType;

    @SerializedName("url")
    @Param(description = "Carrier API base URL")
    private String url;

    @SerializedName("username")
    @Param(description = "API username")
    private String username;

    @SerializedName("enabled")
    @Param(description = "Whether the account is synced")
    private Boolean enabled;

    @SerializedName("lastsync")
    @Param(description = "Last sync time")
    private Date lastSync;

    @SerializedName("lastsyncresult")
    @Param(description = "Last sync outcome")
    private String lastSyncResult;

    @SerializedName("connectioncount")
    @Param(description = "Number of active connections")
    private Integer connectionCount;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    public SiteConnectionProviderResponse() {
        setObjectName("siteconnectionprovider");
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

    public void setProviderType(String providerType) {
        this.providerType = providerType;
    }

    public String getProviderType() {
        return providerType;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getUrl() {
        return url;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getUsername() {
        return username;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setLastSync(Date lastSync) {
        this.lastSync = lastSync;
    }

    public Date getLastSync() {
        return lastSync;
    }

    public void setLastSyncResult(String lastSyncResult) {
        this.lastSyncResult = lastSyncResult;
    }

    public String getLastSyncResult() {
        return lastSyncResult;
    }

    public void setConnectionCount(Integer connectionCount) {
        this.connectionCount = connectionCount;
    }

    public Integer getConnectionCount() {
        return connectionCount;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getCreated() {
        return created;
    }
}
