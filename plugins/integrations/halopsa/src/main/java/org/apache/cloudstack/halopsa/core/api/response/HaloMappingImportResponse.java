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

import java.util.List;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class HaloMappingImportResponse extends BaseResponse {
    @SerializedName("dryrun")
    @Param(description = "True when nothing was written")
    private Boolean dryRun;

    @SerializedName("total")
    @Param(description = "Input rows")
    private Integer total;

    @SerializedName("create")
    @Param(description = "Rows created (or that would be created)")
    private Integer create;

    @SerializedName("skipidentical")
    @Param(description = "Rows already mapped the same way")
    private Integer skipIdentical;

    @SerializedName("conflict")
    @Param(description = "Rows that conflict or could not be resolved")
    private Integer conflict;

    @SerializedName("skipnoclient")
    @Param(description = "Rows with no Halo client")
    private Integer skipNoClient;

    @SerializedName("skipnotconfirmed")
    @Param(description = "Rows not yet confirmed")
    private Integer skipNotConfirmed;

    @SerializedName("rows")
    @Param(description = "One outcome per input row")
    private List<HaloMappingImportRowResponse> rows;

    public HaloMappingImportResponse() {
        setObjectName("halomappingimport");
    }

    public Boolean getDryRun() {
        return dryRun;
    }

    public void setDryRun(Boolean dryRun) {
        this.dryRun = dryRun;
    }

    public Integer getTotal() {
        return total;
    }

    public void setTotal(Integer total) {
        this.total = total;
    }

    public Integer getCreate() {
        return create;
    }

    public void setCreate(Integer create) {
        this.create = create;
    }

    public Integer getSkipIdentical() {
        return skipIdentical;
    }

    public void setSkipIdentical(Integer skipIdentical) {
        this.skipIdentical = skipIdentical;
    }

    public Integer getConflict() {
        return conflict;
    }

    public void setConflict(Integer conflict) {
        this.conflict = conflict;
    }

    public Integer getSkipNoClient() {
        return skipNoClient;
    }

    public void setSkipNoClient(Integer skipNoClient) {
        this.skipNoClient = skipNoClient;
    }

    public Integer getSkipNotConfirmed() {
        return skipNotConfirmed;
    }

    public void setSkipNotConfirmed(Integer skipNotConfirmed) {
        this.skipNotConfirmed = skipNotConfirmed;
    }

    public List<HaloMappingImportRowResponse> getRows() {
        return rows;
    }

    public void setRows(List<HaloMappingImportRowResponse> rows) {
        this.rows = rows;
    }
}
