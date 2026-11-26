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
package org.apache.cloudstack.siteconnection.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionJobResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the run")
    private String id;

    @SerializedName("siteconnectionid")
    @Param(description = "ID of the connection")
    private String connectionId;

    @SerializedName("siteconnectionname")
    @Param(description = "Name of the connection")
    private String connectionName;

    @SerializedName("action")
    @Param(description = "Action ID")
    private String action;

    @SerializedName("actionname")
    @Param(description = "Carrier name of the action")
    private String actionName;

    @SerializedName("state")
    @Param(description = "Running, Completed, Failed or TimedOut")
    private String state;

    @SerializedName("result")
    @Param(description = "Carrier verdict")
    private String result;

    @SerializedName("output")
    @Param(description = "Carrier output (JSON)")
    private String output;

    @SerializedName("username")
    @Param(description = "Who ran it")
    private String userName;

    @SerializedName("created")
    @Param(description = "Started")
    private Date created;

    @SerializedName("completed")
    @Param(description = "Finished")
    private Date completed;

    public SiteConnectionJobResponse() {
        setObjectName("siteconnectionjob");
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public void setConnectionId(String connectionId) {
        this.connectionId = connectionId;
    }

    public String getConnectionId() {
        return connectionId;
    }

    public void setConnectionName(String connectionName) {
        this.connectionName = connectionName;
    }

    public String getConnectionName() {
        return connectionName;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getAction() {
        return action;
    }

    public void setActionName(String actionName) {
        this.actionName = actionName;
    }

    public String getActionName() {
        return actionName;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getState() {
        return state;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getResult() {
        return result;
    }

    public void setOutput(String output) {
        this.output = output;
    }

    public String getOutput() {
        return output;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getUserName() {
        return userName;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getCreated() {
        return created;
    }

    public void setCompleted(Date completed) {
        this.completed = completed;
    }

    public Date getCompleted() {
        return completed;
    }
}
