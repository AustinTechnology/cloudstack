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
package org.apache.cloudstack.voice.phones.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** An extension of the PBX, with how many deskphones it already has. */
public class VoicePhoneExtensionOptionResponse extends BaseResponse {
    @SerializedName("number")
    @Param(description = "Extension number")
    private String number;

    @SerializedName("name")
    @Param(description = "Caller ID name")
    private String name;

    @SerializedName("phones")
    @Param(description = "Deskphones already assigned to this extension (a PBX allows several)")
    private Integer phones;

    @SerializedName("phonemodels")
    @Param(description = "Models of those phones, comma separated")
    private String phoneModels;

    public VoicePhoneExtensionOptionResponse() {
        setObjectName("voicephoneextension");
    }

    public void setNumber(String v) {
        this.number = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setPhones(Integer v) {
        this.phones = v;
    }

    public void setPhoneModels(String v) {
        this.phoneModels = v;
    }
}
