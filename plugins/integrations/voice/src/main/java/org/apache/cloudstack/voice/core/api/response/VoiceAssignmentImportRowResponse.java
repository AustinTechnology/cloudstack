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

/** Outcome of one imported assignment row */
public class VoiceAssignmentImportRowResponse extends BaseResponse {
    @SerializedName("subjecttype")
    @Param(description = "Subject type")
    private String subjectType;

    @SerializedName("subjectkey")
    @Param(description = "Subject key")
    private String subjectKey;

    @SerializedName("domain")
    @Param(description = "Domain as given")
    private String domain;

    @SerializedName("outcome")
    @Param(description = "create, created, conflict, unknowndomain, skipped or invalid")
    private String outcome;

    @SerializedName("message")
    @Param(description = "Detail")
    private String message;

    public VoiceAssignmentImportRowResponse() {
        setObjectName("voiceassignmentimportrow");
    }

    public void setSubjectType(String v) {
        this.subjectType = v;
    }

    public void setSubjectKey(String v) {
        this.subjectKey = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setOutcome(String v) {
        this.outcome = v;
    }

    public void setMessage(String v) {
        this.message = v;
    }
}
