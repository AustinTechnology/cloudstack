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
package org.apache.cloudstack.storage.sharedfs.smb.shares.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A share of a file server. */
public class FileShareResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the share")
    private String id;

    @SerializedName("fileserverid")
    @Param(description = "ID of the file server")
    private String fileServerId;

    @SerializedName("fileservername")
    @Param(description = "Name of the file server")
    private String fileServerName;

    @SerializedName("name")
    @Param(description = "Share name; the last part of the UNC path")
    private String name;

    @SerializedName("description")
    @Param(description = "Description")
    private String description;

    @SerializedName("path")
    @Param(description = "Path of the share on the file server")
    private String path;

    @SerializedName("uncpath")
    @Param(description = "UNC path clients connect to")
    private String uncPath;

    @SerializedName("abe")
    @Param(description = "Whether access based enumeration is on")
    private Boolean abe;

    @SerializedName("quotabytes")
    @Param(description = "Quota in bytes; empty when the share has none")
    private Long quotaBytes;

    @SerializedName("usedbytes")
    @Param(description = "Bytes used, as last reported by the file server; empty when not reported yet")
    private Long usedBytes;

    @SerializedName("fullcontrol")
    @Param(description = "Groups or users given full control when the share was created or last re-applied, comma separated")
    private String fullControl;

    @SerializedName("change")
    @Param(description = "Groups or users given change, comma separated")
    private String change;

    @SerializedName("read")
    @Param(description = "Groups or users given read, comma separated")
    private String read;

    @SerializedName("state")
    @Param(description = "creating, ready, deleting or failed")
    private String state;

    @SerializedName("error")
    @Param(description = "Why the file server could not apply the share, when it reported a problem")
    private String error;

    @SerializedName("account")
    @Param(description = "Owning account")
    private String account;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("created")
    @Param(description = "When the share was created")
    private Date created;

    public FileShareResponse() {
        setObjectName("fileshare");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setFileServerId(String v) {
        this.fileServerId = v;
    }

    public void setFileServerName(String v) {
        this.fileServerName = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setPath(String v) {
        this.path = v;
    }

    public void setUncPath(String v) {
        this.uncPath = v;
    }

    public void setAbe(Boolean v) {
        this.abe = v;
    }

    public void setQuotaBytes(Long v) {
        this.quotaBytes = v;
    }

    public void setUsedBytes(Long v) {
        this.usedBytes = v;
    }

    public void setFullControl(String v) {
        this.fullControl = v;
    }

    public void setChange(String v) {
        this.change = v;
    }

    public void setRead(String v) {
        this.read = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setError(String v) {
        this.error = v;
    }

    public void setAccount(String v) {
        this.account = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
