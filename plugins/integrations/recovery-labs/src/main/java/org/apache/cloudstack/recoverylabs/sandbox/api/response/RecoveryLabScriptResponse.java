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
package org.apache.cloudstack.recoverylabs.sandbox.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One version of a stored verifier script (DESIGN 6.3). The body is returned to a Root Admin only. */
public class RecoveryLabScriptResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of this version of the script")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the script, as a check's params.script refers to it")
    private String name;

    @SerializedName("version")
    @Param(description = "Version number; an edit creates the next one and a run records the version it used")
    private Integer version;

    @SerializedName("description")
    @Param(description = "What the script checks")
    private String description;

    @SerializedName("interpreter")
    @Param(description = "sh or powershell")
    private String interpreter;

    @SerializedName("timeoutsec")
    @Param(description = "Seconds the script may run (at most 300)")
    private Integer timeoutSec;

    @SerializedName("body")
    @Param(description = "The script text (Root Admin only)")
    private String body;

    @SerializedName("bodysize")
    @Param(description = "Size of the script text in bytes")
    private Integer bodySize;

    @SerializedName("createdby")
    @Param(description = "Who wrote this version")
    private String createdBy;

    @SerializedName("created")
    @Param(description = "When this version was written")
    private Date created;

    public RecoveryLabScriptResponse() {
        setObjectName("recoverylabscript");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setVersion(Integer v) {
        this.version = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setInterpreter(String v) {
        this.interpreter = v;
    }

    public void setTimeoutSec(Integer v) {
        this.timeoutSec = v;
    }

    public void setBody(String v) {
        this.body = v;
    }

    public void setBodySize(Integer v) {
        this.bodySize = v;
    }

    public void setCreatedBy(String v) {
        this.createdBy = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
