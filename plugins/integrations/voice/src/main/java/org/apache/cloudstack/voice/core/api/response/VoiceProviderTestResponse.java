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

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** Result of a login and account check */
public class VoiceProviderTestResponse extends BaseResponse {
    @SerializedName("ok")
    @Param(description = "Whether the login worked and the session is on the right account")
    private Boolean ok;

    @SerializedName("account")
    @Param(description = "Account the session is viewing")
    private String account;

    @SerializedName("netsipaccount")
    @Param(description = "NetSIP account the session is on")
    private String netsipAccount;

    @SerializedName("message")
    @Param(description = "Detail")
    private String message;

    public VoiceProviderTestResponse() {
        setObjectName("voiceprovidertest");
    }

    public void setOk(Boolean v) {
        this.ok = v;
    }

    public void setAccount(String v) {
        this.account = v;
    }

    public void setNetsipAccount(String v) {
        this.netsipAccount = v;
    }

    public void setMessage(String v) {
        this.message = v;
    }
}
