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
package org.apache.cloudstack.licensing.report.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** A monthly SPLA report (draft or final) */
public class SplaReportResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the report")
    private String id;

    @SerializedName("period")
    @Param(description = "Period key, for example halo:2026-11")
    private String period;

    @SerializedName("periodfrom")
    @Param(description = "First GMT day of the period")
    private String periodfrom;

    @SerializedName("periodto")
    @Param(description = "First GMT day after the period")
    private String periodto;

    @SerializedName("state")
    @Param(description = "draft or final")
    private String state;

    @SerializedName("generated")
    @Param(description = "When the lines were last generated")
    private java.util.Date generated;

    @SerializedName("generatedby")
    @Param(description = "Who generated it")
    private String generatedby;

    @SerializedName("finalised")
    @Param(description = "When it was finalised")
    private java.util.Date finalised;

    @SerializedName("finalisedby")
    @Param(description = "Who finalised it")
    private String finalisedby;

    @SerializedName("exportsha256")
    @Param(description = "SHA-256 of the export ZIP (final reports)")
    private String exportsha256;

    @SerializedName("linecount")
    @Param(description = "Lines in the report")
    private Integer linecount;

    @SerializedName("adjustmentcount")
    @Param(description = "Adjustments recorded for this period")
    private Integer adjustmentcount;

    @SerializedName("exceptions")
    @Param(description = "JSON list of exceptions (unknown OS, unknown cores, gaps and so on)")
    private String exceptions;

    public SplaReportResponse() {
        setObjectName("splareport");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setPeriod(String v) {
        this.period = v;
    }

    public void setPeriodfrom(String v) {
        this.periodfrom = v;
    }

    public void setPeriodto(String v) {
        this.periodto = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setGenerated(java.util.Date v) {
        this.generated = v;
    }

    public void setGeneratedby(String v) {
        this.generatedby = v;
    }

    public void setFinalised(java.util.Date v) {
        this.finalised = v;
    }

    public void setFinalisedby(String v) {
        this.finalisedby = v;
    }

    public void setExportsha256(String v) {
        this.exportsha256 = v;
    }

    public void setLinecount(Integer v) {
        this.linecount = v;
    }

    public void setAdjustmentcount(Integer v) {
        this.adjustmentcount = v;
    }

    public void setExceptions(String v) {
        this.exceptions = v;
    }
}
