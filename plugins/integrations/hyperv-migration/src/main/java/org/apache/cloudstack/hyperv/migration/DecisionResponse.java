// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import org.apache.cloudstack.api.BaseResponse;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class DecisionResponse extends BaseResponse {
    @SerializedName("name") @Param(description = "Decision ID") String name;
    @SerializedName("explanation") @Param(description = "Operator guidance") String explanation;
    @SerializedName("defaultChoice") @Param(description = "Safe default") String defaultChoice;
    @SerializedName("choices") @Param(description = "Available answers") java.util.List<String> choices;
    @SerializedName("requiresConfirmation") @Param(description = "Separate confirmation required") boolean requiresConfirmation;
    @SerializedName("revision") @Param(description = "Engine revision") long revision;
    @SerializedName("guardReady") @Param(description = "Record guard readiness") boolean guardReady;
    @SerializedName("alternatives") @Param(description = "Other decisions the engine accepts instead of this one (name, explanation)") java.util.List<java.util.Map<String, String>> alternatives;
    @SerializedName("reviewData") @Param(description = "Allowlisted guest adapter review") java.util.List<java.util.Map<String, String>> reviewData;
    public DecisionResponse() { setObjectName("decision"); }
}
