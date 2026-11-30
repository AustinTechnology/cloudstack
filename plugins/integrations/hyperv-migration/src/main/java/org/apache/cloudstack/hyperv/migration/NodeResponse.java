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

import java.util.List;
import org.apache.cloudstack.api.BaseResponse;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class NodeResponse extends BaseResponse {
    @SerializedName("id") @Param(description = "Access record UUID") String id;
    @SerializedName("clusterUuid") @Param(description = "Target cluster UUID") String clusterUuid;
    @SerializedName("name") @Param(description = "Target cluster name") String name;
    @SerializedName("sshUser") @Param(description = "SSH user") String sshUser;
    @SerializedName("engineSha256") @Param(description = "Expected engine SHA-256") String engineSha256;
    @SerializedName("pinnedHostnames") @Param(description = "Enrolled CloudStack host UUIDs") List<String> pinnedHostnames;
    @SerializedName("pinnedHosts") @Param(description = "Enrolled CloudStack hosts (id and name)") List<java.util.Map<String, String>> pinnedHosts;
    @SerializedName("publicKey") @Param(description = "Migration public key") String publicKey;
    @SerializedName("authorizedKeysLine") @Param(description = "Restricted key entry") String authorizedKeysLine;
    @SerializedName("tested") @Param(description = "Current verification result") boolean tested;
    @SerializedName("readiness") @Param(description = "Access check") String readiness;
    public NodeResponse() { setObjectName("nodeaccess"); }
}
