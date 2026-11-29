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

/** A numbers-lane voiceemergencylocation. */
public class VoiceEmergencyLocationResponse extends VoiceWriteResponse {
    @SerializedName("id")
    @Param(description = "ID of the location")
    private String id;

    @SerializedName("carrierid")
    @Param(description = "The carrier's location id")
    private String carrierid;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("address")
    @Param(description = "Formatted address")
    private String address;

    @SerializedName("missingfields")
    @Param(description = "Missing mandatory IPND fields")
    private String missingfields;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainid;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    public VoiceEmergencyLocationResponse() {
        setObjectName("voiceemergencylocation");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setCarrierid(String v) {
        this.carrierid = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setAddress(String v) {
        this.address = v;
    }

    public void setMissingfields(String v) {
        this.missingfields = v;
    }

    public void setDomainid(String v) {
        this.domainid = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }
}
