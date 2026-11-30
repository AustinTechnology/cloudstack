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

import java.util.Map;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

public class PlanResponse extends BaseResponse {
    @SerializedName("id") @Param(description="Plugin job UUID after creation") String id;
    @SerializedName("digest") @Param(description="Identity of the reviewed plan") String digest;
    @SerializedName("review") @Param(description="Validated plan choices") Map<String,Object> review;
    @SerializedName("names") @Param(description="Display names for the UUIDs in the review") Map<String,String> names;
    public PlanResponse() { setObjectName("plan"); }
}
