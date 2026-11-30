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

public class JobResponse extends BaseResponse {
    @SerializedName("id") @Param(description = "CloudStack job UUID") String id;
    @SerializedName("phase") @Param(description = "Current phase") String phase;
    @SerializedName("sourceGuid") @Param(description = "Source VM GUID") String sourceGuid;
    @SerializedName("sourceName") @Param(description = "Saved source") String sourceName;
    @SerializedName("targetNode") @Param(description = "Target host UUID") String targetNode;
    @SerializedName("targetVmid") @Param(description = "Target VMID") int targetVmid;
    @SerializedName("revision") @Param(description = "Engine revision") long revision;
    @SerializedName("pendingDecision") @Param(description = "Pending decision") String pendingDecision;
    @SerializedName("archived") @Param(description = "Record archived") boolean archived;
    @SerializedName("workerStatus") @Param(description = "Worker status at last readback") String workerStatus;
    @SerializedName("requiresHold") @Param(description = "Pending decision needs a hold") boolean requiresHold;
    @SerializedName("status") @Param(description = "Operator status: In Progress, Failed, Completed or Input Required") String status;
    @SerializedName("sourceVmName") @Param(description = "Hyper-V VM name") String sourceVmName;
    @SerializedName("targetNodeName") @Param(description = "Target CloudStack host name") String targetNodeName;
    @SerializedName("targetClusterId") @Param(description = "Target cluster UUID") String targetClusterId;
    @SerializedName("targetClusterName") @Param(description = "Target cluster name") String targetClusterName;
    public JobResponse() { setObjectName("job"); }
}
