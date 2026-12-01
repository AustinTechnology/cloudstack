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

/** A rateplan to category rule */
public class VoiceCategoryRuleResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the rule")
    public String id;

    @SerializedName("priority")
    @Param(description = "Lower runs first; first match wins")
    public Integer priority;

    @SerializedName("direction")
    @Param(description = "in or out; empty = both")
    public String direction;

    @SerializedName("rateplanregex")
    @Param(description = "Regex on the OTW rateplan")
    public String rateplanRegex;

    @SerializedName("destinationregex")
    @Param(description = "Regex on the destination")
    public String destinationRegex;

    @SerializedName("sourceregex")
    @Param(description = "Regex on the source")
    public String sourceRegex;

    @SerializedName("category")
    @Param(description = "The category assigned")
    public String category;

    @SerializedName("description")
    @Param(description = "Note")
    public String description;

    @SerializedName("enabled")
    @Param(description = "Whether the rule is used")
    public Boolean enabled;

    public VoiceCategoryRuleResponse() {
        setObjectName("categoryrule");
    }
}
