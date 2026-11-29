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
package org.apache.cloudstack.voice.pbx.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** The one-time configuration sheet for a Grandstream or other ATA. The password is shown here only. */
public class VoiceAtaConfigResponse extends BaseResponse {
    @SerializedName("trunkid")
    @Param(description = "ID of the trunk")
    private String trunkId;

    @SerializedName("sipserver")
    @Param(description = "SIP server (registrar and outbound proxy)")
    private String sipServer;

    @SerializedName("sipport")
    @Param(description = "SIP port")
    private Integer sipPort;

    @SerializedName("sipuser")
    @Param(description = "SIP user ID")
    private String sipUser;

    @SerializedName("authuser")
    @Param(description = "Authenticate ID")
    private String authUser;

    @SerializedName("password")
    @Param(description = "SIP password", isSensitive = true)
    private String password;

    @SerializedName("transport")
    @Param(description = "Transport")
    private String transport;

    @SerializedName("codecs")
    @Param(description = "Preferred codecs in order")
    private String codecs;

    @SerializedName("numbers")
    @Param(description = "Numbers routed to the device, comma separated")
    private String numbers;

    @SerializedName("instructions")
    @Param(description = "What to enter on the device")
    private String instructions;

    @SerializedName("voicejobid")
    @Param(description = "ID of the job")
    private String jobId;

    public VoiceAtaConfigResponse() {
        setObjectName("voiceataconfig");
    }

    public void setTrunkId(String v) {
        this.trunkId = v;
    }

    public void setSipServer(String v) {
        this.sipServer = v;
    }

    public void setSipPort(Integer v) {
        this.sipPort = v;
    }

    public void setSipUser(String v) {
        this.sipUser = v;
    }

    public void setAuthUser(String v) {
        this.authUser = v;
    }

    public void setPassword(String v) {
        this.password = v;
    }

    public void setTransport(String v) {
        this.transport = v;
    }

    public void setCodecs(String v) {
        this.codecs = v;
    }

    public void setNumbers(String v) {
        this.numbers = v;
    }

    public void setInstructions(String v) {
        this.instructions = v;
    }

    public void setJobId(String v) {
        this.jobId = v;
    }

}
