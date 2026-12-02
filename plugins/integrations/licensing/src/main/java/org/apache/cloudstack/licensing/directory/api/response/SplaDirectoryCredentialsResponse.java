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
package org.apache.cloudstack.licensing.directory.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** State of the Graph app credentials; the secret itself is never returned */
public class SplaDirectoryCredentialsResponse extends BaseResponse {
    @SerializedName("clientid")
    @Param(description = "Application (client) id")
    private String clientId;

    @SerializedName("secretset")
    @Param(description = "A client secret is stored")
    private Boolean secretSet;

    @SerializedName("mode")
    @Param(description = "Directory mode now in force (off or live)")
    private String mode;

    public SplaDirectoryCredentialsResponse() {
        setObjectName("spladirectorycredentials");
    }

    public void setClientId(String v) {
        this.clientId = v;
    }

    public void setSecretSet(Boolean v) {
        this.secretSet = v;
    }

    public void setMode(String v) {
        this.mode = v;
    }

    public String getClientId() {
        return clientId;
    }

    public Boolean getSecretSet() {
        return secretSet;
    }

    public String getMode() {
        return mode;
    }
}
