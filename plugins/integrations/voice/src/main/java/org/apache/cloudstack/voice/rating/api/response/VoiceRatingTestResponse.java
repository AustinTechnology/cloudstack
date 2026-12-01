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

/** The tester's answer for one CDR line */
public class VoiceRatingTestResponse extends BaseResponse {
    @SerializedName("line")
    @Param(description = "Line number")
    public Integer line;

    @SerializedName("callid")
    @Param(description = "Call ID")
    public String callId;

    @SerializedName("datetime")
    @Param(description = "Date Time as pasted (AEST)")
    public String dateTime;

    @SerializedName("direction")
    @Param(description = "in or out")
    public String direction;

    @SerializedName("destination")
    @Param(description = "Destination")
    public String destination;

    @SerializedName("durationseconds")
    @Param(description = "Seconds")
    public Integer durationSeconds;

    @SerializedName("rateplan")
    @Param(description = "OTW rateplan")
    public String rateplan;

    @SerializedName("costex")
    @Param(description = "OTW cost ex GST")
    public String costEx;

    @SerializedName("category")
    @Param(description = "Category (or excluded / emergency / uncategorised)")
    public String category;

    @SerializedName("offering")
    @Param(description = "Offering that rated it")
    public String offering;

    @SerializedName("chargeex")
    @Param(description = "Charge ex GST")
    public String chargeEx;

    @SerializedName("planseconds")
    @Param(description = "Seconds covered by the call plan")
    public Integer planSeconds;

    @SerializedName("rateerror")
    @Param(description = "Why it could not be rated")
    public String rateError;

    @SerializedName("error")
    @Param(description = "Why the line could not be read")
    public String error;

    public VoiceRatingTestResponse() {
        setObjectName("ratingtest");
    }
}
