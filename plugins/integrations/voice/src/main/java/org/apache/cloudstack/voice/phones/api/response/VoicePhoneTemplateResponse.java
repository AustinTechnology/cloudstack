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

/** A provisioning template the PBX offers for a model. */
public class VoicePhoneTemplateResponse extends BaseResponse {
    @SerializedName("templateid")
    @Param(description = "The PBX's own value for the template")
    private String templateId;

    @SerializedName("name")
    @Param(description = "Template name: this is what addVoicePhone takes")
    private String name;

    public VoicePhoneTemplateResponse() {
        setObjectName("voicephonetemplate");
    }

    public void setTemplateId(String v) {
        this.templateId = v;
    }

    public void setName(String v) {
        this.name = v;
    }
}
