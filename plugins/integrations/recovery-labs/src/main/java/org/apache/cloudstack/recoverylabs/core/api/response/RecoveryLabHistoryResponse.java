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

/** A History row. */
public class RecoveryLabHistoryResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the History row")
    private String id;

    @SerializedName("resourcetype")
    @Param(description = "Resource type (run, run_vm, job, source, lab)")
    private String resourceType;

    @SerializedName("resourceid")
    @Param(description = "Resource ID")
    private String resourceId;

    @SerializedName("eventtype")
    @Param(description = "Event type")
    private String eventType;

    @SerializedName("description")
    @Param(description = "What happened")
    private String description;

    @SerializedName("username")
    @Param(description = "Who did it")
    private String username;

    @SerializedName("created")
    @Param(description = "When")
    private Date created;

    public RecoveryLabHistoryResponse() {
        setObjectName("recoverylabhistory");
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

    public void setEventType(String v) {
        this.eventType = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setUsername(String v) {
        this.username = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
