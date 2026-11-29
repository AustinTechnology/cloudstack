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
package org.apache.cloudstack.voice.core.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A per-domain Voice limit and its live usage */
public class VoiceLimitResponse extends BaseResponse {
    @SerializedName("domainid")
    @Param(description = "ID of the domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the domain")
    private String domainName;

    @SerializedName("type")
    @Param(description = "trunks, dids, channels, pbxs or phones")
    private String type;

    @SerializedName("key")
    @Param(description = "The setting that holds the maximum")
    private String key;

    @SerializedName("used")
    @Param(description = "Live usage of the domain and its children")
    private Long used;

    @SerializedName("max")
    @Param(description = "Maximum, -1 for unlimited")
    private Long max;

    @SerializedName("source")
    @Param(description = "domain, global or default")
    private String source;

    public VoiceLimitResponse() {
        setObjectName("voicelimit");
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomainName(String v) {
        this.domainName = v;
    }

    public void setType(String v) {
        this.type = v;
    }

    public void setKey(String v) {
        this.key = v;
    }

    public void setUsed(Long v) {
        this.used = v;
    }

    public void setMax(Long v) {
        this.max = v;
    }

    public void setSource(String v) {
        this.source = v;
    }
}
