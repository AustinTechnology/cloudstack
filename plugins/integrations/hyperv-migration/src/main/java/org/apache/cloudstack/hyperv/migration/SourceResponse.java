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

public class SourceResponse extends BaseResponse {
    @SerializedName("id") @Param(description = "Saved source UUID") private String id;
    @SerializedName("name") @Param(description = "Display name") private String name;
    @SerializedName("seedHosts") @Param(description = "Enrolled hosts") private List<String> seedHosts;
    @SerializedName("transport") @Param(description = "WinRM authentication") private String transport;
    @SerializedName("trustProfile") @Param(description = "Operator trust profile") private String trustProfile;
    @SerializedName("tlsVerify") @Param(description = "TLS verification required") private boolean tlsVerify;

    @SerializedName("clusterUuid") @Param(description = "Optional existing external source cluster UUID") String clusterUuid;

    public SourceResponse(TrustedSourceBinding.SourceRecord row) {
        setObjectName("source");
        id = row.uuid();
        name = row.name();
        seedHosts = row.enrolledHosts();
        transport = row.transport().name();
        trustProfile = row.trustProfile();
        tlsVerify = true;
    }
}
