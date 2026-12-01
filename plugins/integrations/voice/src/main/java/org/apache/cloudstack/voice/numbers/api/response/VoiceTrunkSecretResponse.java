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
package org.apache.cloudstack.voice.numbers.api.response;



import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A numbers-lane voicetrunksecret. */
public class VoiceTrunkSecretResponse extends VoiceWriteResponse {
    @SerializedName("id")
    @Param(description = "ID of the trunk")
    private String id;

    @SerializedName("sipuser")
    @Param(description = "SIP user")
    private String sipuser;

    @SerializedName("type")
    @Param(description = "Trunk type")
    private String type;

    @SerializedName("alias")
    @Param(description = "Alias")
    private String alias;

    @SerializedName("password")
    @Param(description = "The SIP password. Only add, rotate and reveal return it; it is never stored", isSensitive = true)
    private String password;

    public VoiceTrunkSecretResponse() {
        setObjectName("voicetrunksecret");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setSipuser(String v) {
        this.sipuser = v;
    }

    public void setType(String v) {
        this.type = v;
    }

    public void setAlias(String v) {
        this.alias = v;
    }

    public void setPassword(String v) {
        this.password = v;
    }
}
