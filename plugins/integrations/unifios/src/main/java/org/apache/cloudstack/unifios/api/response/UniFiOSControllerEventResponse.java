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
package org.apache.cloudstack.unifios.api.response;

import java.util.Date;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A History row of a controller. */
public class UniFiOSControllerEventResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the history row")
    private String id;

    @SerializedName("created")
    @Param(description = "When it happened")
    private Date created;

    @SerializedName("type")
    @Param(description = "Event type")
    private String type;

    @SerializedName("description")
    @Param(description = "What happened")
    private String description;

    @SerializedName("username")
    @Param(description = "User who caused it, if any")
    private String username;

    public UniFiOSControllerEventResponse() {
        setObjectName("unifioscontrollerevent");
    }

    public String getId() {
        return id;
    }

    public void setId(String v) {
        this.id = v;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date v) {
        this.created = v;
    }

    public String getType() {
        return type;
    }

    public void setType(String v) {
        this.type = v;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String v) {
        this.username = v;
    }
}
