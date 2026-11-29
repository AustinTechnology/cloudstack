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
package org.apache.cloudstack.voice.core.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A carrier account. The password is never returned. */
public class VoiceProviderResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the provider")
    private String id;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("type")
    @Param(description = "Carrier type (otw)")
    private String type;

    @SerializedName("accountref")
    @Param(description = "Carrier account reference (for OTW the customer account, for example 237082)")
    private String accountRef;

    @SerializedName("netsipaccount")
    @Param(description = "NetSIP account the session must be on, if set")
    private String netsipAccount;

    @SerializedName("baseurl")
    @Param(description = "Portal base URL")
    private String baseUrl;

    @SerializedName("username")
    @Param(description = "Portal user name")
    private String username;

    @SerializedName("haspassword")
    @Param(description = "Whether a password is stored (write-only)")
    private Boolean hasPassword;

    @SerializedName("enabled")
    @Param(description = "Whether the provider is in use")
    private Boolean enabled;

    @SerializedName("lastok")
    @Param(description = "Last successful call")
    private Date lastOk;

    @SerializedName("lasterror")
    @Param(description = "Last error")
    private String lastError;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    public VoiceProviderResponse() {
        setObjectName("voiceprovider");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setType(String v) {
        this.type = v;
    }

    public void setAccountRef(String v) {
        this.accountRef = v;
    }

    public void setNetsipAccount(String v) {
        this.netsipAccount = v;
    }

    public void setBaseUrl(String v) {
        this.baseUrl = v;
    }

    public void setUsername(String v) {
        this.username = v;
    }

    public void setHasPassword(Boolean v) {
        this.hasPassword = v;
    }

    public void setEnabled(Boolean v) {
        this.enabled = v;
    }

    public void setLastOk(Date v) {
        this.lastOk = v;
    }

    public void setLastError(String v) {
        this.lastError = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
