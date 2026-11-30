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
package org.apache.cloudstack.voice.ordering.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** An emergency (IPND) location of the carrier account, as the order form offers it */
public class VoiceOrderLocationResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Carrier location id")
    private String id;

    @SerializedName("text")
    @Param(description = "Location name and address")
    private String text;

    @SerializedName("missingfields")
    @Param(description = "Mandatory IPND fields still missing, comma separated")
    private String missingFields;

    public VoiceOrderLocationResponse() {
        setObjectName("voiceorderlocation");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setText(String v) {
        this.text = v;
    }

    public void setMissingFields(String v) {
        this.missingFields = v;
    }
}
