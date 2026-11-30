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

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A dated trunk to offering row */
public class VoiceTrunkOfferingResponse extends BaseResponse {
    @SerializedName("trunkid")
    @Param(description = "ID of the trunk")
    public String trunkId;

    @SerializedName("offeringid")
    @Param(description = "ID of the offering")
    public String offeringId;

    @SerializedName("offering")
    @Param(description = "Name of the offering")
    public String offering;

    @SerializedName("validfrom")
    @Param(description = "Start of the window (UTC)")
    public Date validFrom;

    @SerializedName("validto")
    @Param(description = "End of the window, empty while open")
    public Date validTo;

    @SerializedName("reason")
    @Param(description = "Why it changed")
    public String reason;

    @SerializedName("reratecalls")
    @Param(description = "Imported, unbilled calls from the start of the window that the CDR lane will re-rate")
    public Long rerateCalls;

    public VoiceTrunkOfferingResponse() {
        setObjectName("trunkoffering");
    }
}
