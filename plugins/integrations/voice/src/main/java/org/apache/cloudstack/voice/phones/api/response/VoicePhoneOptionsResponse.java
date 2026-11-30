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

import java.util.List;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** The choices the deskphone forms offer for one PBX (and one model). Read from the PBX; nothing in it is a credential. */
public class VoicePhoneOptionsResponse extends BaseResponse {
    @SerializedName("pbxid")
    @Param(description = "ID of the PBX")
    private String pbxId;

    @SerializedName("models")
    @Param(description = "Yealink models the PBX lists", responseObject = VoicePhoneModelResponse.class)
    private List<VoicePhoneModelResponse> models;

    @SerializedName("extensions")
    @Param(description = "Extensions of the PBX", responseObject = VoicePhoneExtensionOptionResponse.class)
    private List<VoicePhoneExtensionOptionResponse> extensions;

    @SerializedName("model")
    @Param(description = "The model the methods and templates are for (empty when no model was given)")
    private String model;

    @SerializedName("methods")
    @Param(description = "Provisioning methods the PBX offers for the model, for example pnp, dhcp, rps")
    private List<String> methods;

    @SerializedName("templates")
    @Param(description = "Provisioning templates the PBX offers for the model", responseObject = VoicePhoneTemplateResponse.class)
    private List<VoicePhoneTemplateResponse> templates;

    public VoicePhoneOptionsResponse() {
        setObjectName("voicephoneoptions");
    }

    public void setPbxId(String v) {
        this.pbxId = v;
    }

    public void setModels(List<VoicePhoneModelResponse> v) {
        this.models = v;
    }

    public void setExtensions(List<VoicePhoneExtensionOptionResponse> v) {
        this.extensions = v;
    }

    public void setModel(String v) {
        this.model = v;
    }

    public void setMethods(List<String> v) {
        this.methods = v;
    }

    public void setTemplates(List<VoicePhoneTemplateResponse> v) {
        this.templates = v;
    }
}
