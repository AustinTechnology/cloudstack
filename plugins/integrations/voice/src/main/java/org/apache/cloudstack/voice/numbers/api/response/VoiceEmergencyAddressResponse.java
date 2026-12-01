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

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One address-search answer (DESIGN 21.4). A row without a LocID only carries the search state (manual or busy) and its message. */
public class VoiceEmergencyAddressResponse extends BaseResponse {
    @SerializedName("locid")
    @Param(description = "nbn LocID")
    private String locid;

    @SerializedName("formatted")
    @Param(description = "The carrier's formatted address")
    private String formatted;

    @SerializedName("parts")
    @Param(description = "Structured address (JSON of Carbon raw_data)")
    private String parts;

    @SerializedName("source")
    @Param(description = "carbon, siteconnection or manual")
    private String source;

    @SerializedName("state")
    @Param(description = "carbon, manual (no search available) or busy")
    private String state;

    @SerializedName("retryafter")
    @Param(description = "Seconds to wait when busy")
    private Integer retryafter;

    @SerializedName("message")
    @Param(description = "A note for the caller")
    private String message;

    @SerializedName("ipndpreview")
    @Param(description = "What OTW would be sent for this candidate (components or free text)")
    private String ipndpreview;

    public VoiceEmergencyAddressResponse() {
        setObjectName("voiceemergencyaddress");
    }

    public void setLocid(String v) {
        this.locid = v;
    }

    public void setFormatted(String v) {
        this.formatted = v;
    }

    public void setParts(String v) {
        this.parts = v;
    }

    public void setSource(String v) {
        this.source = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setRetryafter(Integer v) {
        this.retryafter = v;
    }

    public void setMessage(String v) {
        this.message = v;
    }

    public void setIpndpreview(String v) {
        this.ipndpreview = v;
    }
}
