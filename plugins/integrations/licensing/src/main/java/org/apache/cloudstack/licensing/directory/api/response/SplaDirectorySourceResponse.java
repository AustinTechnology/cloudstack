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

/** A directory source: an Entra group that counts a domain's users, with its last read */
public class SplaDirectorySourceResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the source")
    private String id;

    @SerializedName("domainid")
    @Param(description = "ID of the domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Path of the domain")
    private String domain;

    @SerializedName("kind")
    @Param(description = "Directory kind (entra)")
    private String kind;

    @SerializedName("tenantid")
    @Param(description = "Entra tenant id")
    private String tenantId;

    @SerializedName("groupid")
    @Param(description = "Entra group id")
    private String groupId;

    @SerializedName("groupname")
    @Param(description = "Group name, for display")
    private String groupName;

    @SerializedName("productkeys")
    @Param(description = "Products this group counts, comma separated")
    private String productKeys;

    @SerializedName("enabled")
    @Param(description = "Daily reads on")
    private Boolean enabled;

    @SerializedName("created")
    @Param(description = "Creation time")
    private String created;

    @SerializedName("removed")
    @Param(description = "End time of a deleted source")
    private String removed;

    @SerializedName("lastreadat")
    @Param(description = "Time of the last read, good or failed")
    private String lastReadAt;

    @SerializedName("laststatus")
    @Param(description = "ok or failed")
    private String lastStatus;

    @SerializedName("lastday")
    @Param(description = "GMT day of the last read")
    private String lastDay;

    @SerializedName("lastcount")
    @Param(description = "Count of the last read when it succeeded")
    private Long lastCount;

    @SerializedName("lasterror")
    @Param(description = "HTTP status and Graph error code of a failed read")
    private String lastError;

    @SerializedName("lastokday")
    @Param(description = "GMT day of the last good count (the value carried while reads fail)")
    private String lastOkDay;

    @SerializedName("lastokcount")
    @Param(description = "The last good count")
    private Long lastOkCount;

    @SerializedName("failingdays")
    @Param(description = "Consecutive GMT days whose read failed")
    private Integer failingDays;

    public SplaDirectorySourceResponse() {
        setObjectName("spladirectorysource");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setTenantId(String v) {
        this.tenantId = v;
    }

    public void setGroupId(String v) {
        this.groupId = v;
    }

    public void setGroupName(String v) {
        this.groupName = v;
    }

    public void setProductKeys(String v) {
        this.productKeys = v;
    }

    public void setEnabled(Boolean v) {
        this.enabled = v;
    }

    public void setCreated(String v) {
        this.created = v;
    }

    public void setRemoved(String v) {
        this.removed = v;
    }

    public void setLastReadAt(String v) {
        this.lastReadAt = v;
    }

    public void setLastStatus(String v) {
        this.lastStatus = v;
    }

    public void setLastDay(String v) {
        this.lastDay = v;
    }

    public void setLastCount(Long v) {
        this.lastCount = v;
    }

    public void setLastError(String v) {
        this.lastError = v;
    }

    public void setLastOkDay(String v) {
        this.lastOkDay = v;
    }

    public void setLastOkCount(Long v) {
        this.lastOkCount = v;
    }

    public void setFailingDays(Integer v) {
        this.failingDays = v;
    }

    public String getId() {
        return id;
    }

    public String getDomainId() {
        return domainId;
    }

    public String getDomain() {
        return domain;
    }

    public String getKind() {
        return kind;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getGroupId() {
        return groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public String getProductKeys() {
        return productKeys;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public String getCreated() {
        return created;
    }

    public String getRemoved() {
        return removed;
    }

    public String getLastReadAt() {
        return lastReadAt;
    }

    public String getLastStatus() {
        return lastStatus;
    }

    public String getLastDay() {
        return lastDay;
    }

    public Long getLastCount() {
        return lastCount;
    }

    public String getLastError() {
        return lastError;
    }

    public String getLastOkDay() {
        return lastOkDay;
    }

    public Long getLastOkCount() {
        return lastOkCount;
    }

    public Integer getFailingDays() {
        return failingDays;
    }
}
