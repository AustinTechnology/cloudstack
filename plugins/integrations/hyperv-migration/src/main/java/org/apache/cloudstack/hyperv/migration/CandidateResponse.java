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

public class CandidateResponse extends BaseResponse {
    @SerializedName("sourceGuid") @Param(description = "Source VM GUID") String sourceGuid;
    @SerializedName("name") @Param(description = "VM name") String name;
    @SerializedName("cloudStackVmId") @Param(description = "Matched VM UUID") String cloudStackVmId;
    @SerializedName("owner") @Param(description = "Account") String owner;
    @SerializedName("inCloudStack") @Param(description = "Unique source match") boolean inCloudStack;
    @SerializedName("eligible") @Param(description = "Safe to plan") boolean eligible;
    @SerializedName("blockers") @Param(description = "Eligibility blockers") java.util.List<String> blockers;
    @SerializedName("cpu") @Param(description = "Source vCPU") Integer cpu;
    @SerializedName("memoryBytes") @Param(description = "Source startup memory") Long memoryBytes;
    @SerializedName("disks") @Param(description = "Source disks and verified volume matches") java.util.List<java.util.Map<String, Object>> disks = new java.util.ArrayList<>();
    @SerializedName("nics") @Param(description = "Source adapters and verified network matches") java.util.List<java.util.Map<String, Object>> nics = new java.util.ArrayList<>();
    @SerializedName("accountUuid") @Param(description = "Managed owner UUID") String accountUuid;
    @SerializedName("serviceOfferingUuid") @Param(description = "Managed compute offering UUID") String serviceOfferingUuid;
    @SerializedName("serviceOfferingName") @Param(description = "Managed compute offering name") String serviceOfferingName;
    @SerializedName("cloudStackVmName") @Param(description = "Matched VM name") String cloudStackVmName;
    @SerializedName("warnings") @Param(description = "Differences from CloudStack") java.util.List<String> warnings = new java.util.ArrayList<>();
    public CandidateResponse() { setObjectName("candidate"); }
}
