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
package org.apache.cloudstack.recoverylabs.evidence.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** The evidence store settings. The access key and secret key are write-only and never returned. */
public class RecoveryLabEvidenceStoreResponse extends BaseResponse {
    @SerializedName("endpoint")
    @Param(description = "RGW endpoint the management server uses")
    private String endpoint;

    @SerializedName("publicendpoint")
    @Param(description = "Public RGW endpoint used for presigned downloads; empty means the management server streams downloads")
    private String publicEndpoint;

    @SerializedName("region")
    @Param(description = "Signing region")
    private String region;

    @SerializedName("validatessl")
    @Param(description = "Whether the endpoint certificate is validated")
    private Boolean validateSsl;

    @SerializedName("bucket")
    @Param(description = "Bucket name (setting recoverylabs.evidence.bucket)")
    private String bucket;

    @SerializedName("hasaccesskey")
    @Param(description = "Whether an access key is stored")
    private Boolean hasAccessKey;

    @SerializedName("hassecretkey")
    @Param(description = "Whether a secret key is stored")
    private Boolean hasSecretKey;

    @SerializedName("configured")
    @Param(description = "Whether endpoint and both keys are set")
    private Boolean configured;

    @SerializedName("downloadmode")
    @Param(description = "presigned or streamed")
    private String downloadMode;

    @SerializedName("lastresult")
    @Param(description = "Outcome of the last test")
    private String lastResult;

    @SerializedName("lasttested")
    @Param(description = "When the store was last tested")
    private Date lastTested;

    @SerializedName("updated")
    @Param(description = "When the settings were last changed")
    private Date updated;

    public RecoveryLabEvidenceStoreResponse() {
        setObjectName("recoverylabevidencestore");
    }

    public void setEndpoint(String v) {
        this.endpoint = v;
    }

    public void setPublicEndpoint(String v) {
        this.publicEndpoint = v;
    }

    public void setRegion(String v) {
        this.region = v;
    }

    public void setValidateSsl(Boolean v) {
        this.validateSsl = v;
    }

    public void setBucket(String v) {
        this.bucket = v;
    }

    public void setHasAccessKey(Boolean v) {
        this.hasAccessKey = v;
    }

    public void setHasSecretKey(Boolean v) {
        this.hasSecretKey = v;
    }

    public void setConfigured(Boolean v) {
        this.configured = v;
    }

    public void setDownloadMode(String v) {
        this.downloadMode = v;
    }

    public void setLastResult(String v) {
        this.lastResult = v;
    }

    public void setLastTested(Date v) {
        this.lastTested = v;
    }

    public void setUpdated(Date v) {
        this.updated = v;
    }
}
