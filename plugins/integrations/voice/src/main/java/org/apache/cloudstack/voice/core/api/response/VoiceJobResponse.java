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

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** Async vendor work */
public class VoiceJobResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the job")
    private String id;

    @SerializedName("resourcetype")
    @Param(description = "Resource type")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "Resource ID")
    private String resourceId;

    @SerializedName("kind")
    @Param(description = "Kind of work")
    private String kind;

    @SerializedName("state")
    @Param(description = "Running, Completed, Failed or TimedOut")
    private String state;

    @SerializedName("mode")
    @Param(description = "dryrun or live")
    private String mode;

    @SerializedName("vendorref")
    @Param(description = "Vendor reference")
    private String vendorRef;

    @SerializedName("steps")
    @Param(description = "Per-step state (JSON)")
    private String steps;

    @SerializedName("request")
    @Param(description = "Redacted request")
    private String request;

    @SerializedName("result")
    @Param(description = "Result")
    private String result;

    @SerializedName("error")
    @Param(description = "Error")
    private String error;

    @SerializedName("started")
    @Param(description = "Started")
    private Date started;

    @SerializedName("ended")
    @Param(description = "Ended")
    private Date ended;

    public VoiceJobResponse() {
        setObjectName("voicejob");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setResourceType(String v) {
        this.resourceType = v;
    }

    public void setResourceId(String v) {
        this.resourceId = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setMode(String v) {
        this.mode = v;
    }

    public void setVendorRef(String v) {
        this.vendorRef = v;
    }

    public void setSteps(String v) {
        this.steps = v;
    }

    public void setRequest(String v) {
        this.request = v;
    }

    public void setResult(String v) {
        this.result = v;
    }

    public void setError(String v) {
        this.error = v;
    }

    public void setStarted(Date v) {
        this.started = v;
    }

    public void setEnded(Date v) {
        this.ended = v;
    }
}
