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
package org.apache.cloudstack.halopsa.core.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloOutboxResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "Outbox row id")
    private String id;

    @SerializedName("feature")
    @Param(description = "Feature")
    private String feature;

    @SerializedName("operation")
    @Param(description = "Operation")
    private String operation;

    @SerializedName("naturalkey")
    @Param(description = "Natural key")
    private String naturalKey;

    @SerializedName("method")
    @Param(description = "HTTP method")
    private String method;

    @SerializedName("path")
    @Param(description = "Halo path")
    private String path;

    @SerializedName("mode")
    @Param(description = "dryrun or live")
    private String mode;

    @SerializedName("state")
    @Param(description = "Outbox state")
    private String state;

    @SerializedName("httpstatus")
    @Param(description = "HTTP status")
    private Integer httpStatus;

    @SerializedName("summary")
    @Param(description = "Reconcile or response summary")
    private String summary;

    @SerializedName("haloobjecttype")
    @Param(description = "Halo object type")
    private String haloObjectType;

    @SerializedName("haloobjectid")
    @Param(description = "Halo object id")
    private Long haloObjectId;

    @SerializedName("attempts")
    @Param(description = "Send attempts")
    private Integer attempts;

    @SerializedName("error")
    @Param(description = "Error")
    private String error;

    @SerializedName("payload")
    @Param(description = "Request body (admin only)")
    private String payload;

    @SerializedName("created")
    @Param(description = "Created")
    private Date created;

    @SerializedName("sent")
    @Param(description = "Sent")
    private Date sent;

    @SerializedName("verified")
    @Param(description = "Verified")
    private Date verified;

    public HaloOutboxResponse() {
        setObjectName("halooutbox");
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getFeature() {
        return feature;
    }

    public void setFeature(String feature) {
        this.feature = feature;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getNaturalKey() {
        return naturalKey;
    }

    public void setNaturalKey(String naturalKey) {
        this.naturalKey = naturalKey;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public void setHttpStatus(Integer httpStatus) {
        this.httpStatus = httpStatus;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getHaloObjectType() {
        return haloObjectType;
    }

    public void setHaloObjectType(String haloObjectType) {
        this.haloObjectType = haloObjectType;
    }

    public Long getHaloObjectId() {
        return haloObjectId;
    }

    public void setHaloObjectId(Long haloObjectId) {
        this.haloObjectId = haloObjectId;
    }

    public Integer getAttempts() {
        return attempts;
    }

    public void setAttempts(Integer attempts) {
        this.attempts = attempts;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getSent() {
        return sent;
    }

    public void setSent(Date sent) {
        this.sent = sent;
    }

    public Date getVerified() {
        return verified;
    }

    public void setVerified(Date verified) {
        this.verified = verified;
    }
}
