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

import java.util.List;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** Result of an assignment import */
public class VoiceAssignmentImportResponse extends BaseResponse {
    @SerializedName("dryrun")
    @Param(description = "True when nothing was written")
    private Boolean dryRun;

    @SerializedName("total")
    @Param(description = "Input rows")
    private Integer total;

    @SerializedName("create")
    @Param(description = "Rows created, or that would be created")
    private Integer create;

    @SerializedName("conflict")
    @Param(description = "Rows that overlap an existing assignment")
    private Integer conflict;

    @SerializedName("unknowndomain")
    @Param(description = "Rows whose domain was not found")
    private Integer unknownDomain;

    @SerializedName("skipped")
    @Param(description = "Rows skipped (proposed or unconfirmed)")
    private Integer skipped;

    @SerializedName("rows")
    @Param(description = "One outcome per input row", responseObject = VoiceAssignmentImportRowResponse.class)
    private List<VoiceAssignmentImportRowResponse> rows;

    public VoiceAssignmentImportResponse() {
        setObjectName("voiceassignmentimport");
    }

    public void setDryRun(Boolean v) {
        this.dryRun = v;
    }

    public void setTotal(Integer v) {
        this.total = v;
    }

    public void setCreate(Integer v) {
        this.create = v;
    }

    public void setConflict(Integer v) {
        this.conflict = v;
    }

    public void setUnknownDomain(Integer v) {
        this.unknownDomain = v;
    }

    public void setSkipped(Integer v) {
        this.skipped = v;
    }

    public void setRows(List<VoiceAssignmentImportRowResponse> v) {
        this.rows = v;
    }
}
