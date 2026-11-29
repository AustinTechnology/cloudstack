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
package org.apache.cloudstack.voice.rating.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** One category of an offering's rate card */
public class VoiceOfferingRateResponse extends BaseResponse {
    @SerializedName("category")
    @Param(description = "national, mobile, 13, 1300, 1800, operator or international")
    public String category;

    @SerializedName("mode")
    @Param(description = "rate or markup")
    public String mode;

    @SerializedName("flagfallex")
    @Param(description = "Flagfall per answered call, ex GST")
    public String flagfallEx;

    @SerializedName("inboundperminex")
    @Param(description = "Inbound price per minute, ex GST")
    public String inboundPerMinEx;

    @SerializedName("outboundperminex")
    @Param(description = "Outbound price per minute, ex GST")
    public String outboundPerMinEx;

    @SerializedName("markupmultiplier")
    @Param(description = "Multiplier on OTW cost ex GST (markup mode)")
    public String markupMultiplier;

    public VoiceOfferingRateResponse() {
        setObjectName("rate");
    }
}
