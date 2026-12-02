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
package org.apache.cloudstack.recoverylabs.core.api.response;

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A leftover of a lab run (DESIGN 4.6). */
public class RecoveryLabOrphanResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID to pass to purgeRecoveryLabOrphan")
    private String id;

    @SerializedName("kind")
    @Param(description = "Kind of the leftover")
    private String kind;

    @SerializedName("extref")
    @Param(description = "Reference of the leftover on its system")
    private String extRef;

    @SerializedName("target")
    @Param(description = "Target it was found on")
    private String target;

    @SerializedName("reason")
    @Param(description = "Why it is listed")
    private String reason;

    @SerializedName("allmarkers")
    @Param(description = "Whether delete mode may remove it (every marker matches)")
    private Boolean allMarkers;

    @SerializedName("age")
    @Param(description = "When it was created")
    private Date age;

    @SerializedName("runid")
    @Param(description = "ID of the run that left it, if known")
    private String runId;

    public RecoveryLabOrphanResponse() {
        setObjectName("recoverylaborphan");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setExtRef(String v) {
        this.extRef = v;
    }

    public void setTarget(String v) {
        this.target = v;
    }

    public void setReason(String v) {
        this.reason = v;
    }

    public void setAllMarkers(Boolean v) {
        this.allMarkers = v;
    }

    public void setAge(Date v) {
        this.age = v;
    }

    public void setRunId(String v) {
        this.runId = v;
    }
}
