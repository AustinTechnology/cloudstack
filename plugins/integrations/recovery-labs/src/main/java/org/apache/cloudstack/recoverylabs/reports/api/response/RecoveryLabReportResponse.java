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
package org.apache.cloudstack.recoverylabs.reports.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One run or monthly report (DESIGN 3.7). The Halo fields are for a Root Admin only. */
public class RecoveryLabReportResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the report")
    private String id;

    @SerializedName("kind")
    @Param(description = "run or monthly")
    private String kind;

    @SerializedName("name")
    @Param(description = "Name of the report file")
    private String name;

    @SerializedName("domainid")
    @Param(description = "ID of the customer domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the customer domain")
    private String domain;

    @SerializedName("haloclientid")
    @Param(description = "Halo client id")
    private Long haloClientId;

    @SerializedName("haloclientname")
    @Param(description = "Name of the Halo client")
    private String haloClientName;

    @SerializedName("runid")
    @Param(description = "ID of the run (a run report)")
    private String runId;

    @SerializedName("verificationjobid")
    @Param(description = "ID of the verification job of the run")
    private String verificationJobId;

    @SerializedName("verificationjobname")
    @Param(description = "Name of the verification job of the run")
    private String verificationJobName;

    @SerializedName("period")
    @Param(description = "Calendar month in AWST, YYYY-MM")
    private String period;

    @SerializedName("trigger")
    @Param(description = "run (written when the run finished), manual or schedule")
    private String trigger;

    @SerializedName("result")
    @Param(description = "Result of the run (a run report)")
    private String result;

    @SerializedName("summary")
    @Param(description = "One line: what the report says")
    private String summary;

    @SerializedName("sha256")
    @Param(description = "SHA-256 of the stored report")
    private String sha256;

    @SerializedName("size")
    @Param(description = "Size of the stored report in bytes")
    private Long size;

    @SerializedName("objectkey")
    @Param(description = "Key in the evidence bucket (a Root Admin only)")
    private String objectKey;

    @SerializedName("storage")
    @Param(description = "Where the report is kept")
    private String storage;

    @SerializedName("generated")
    @Param(description = "When the report was generated")
    private Date generated;

    @SerializedName("halonotestate")
    @Param(description = "none, dry_run, sent, failed or off (a Root Admin only)")
    private String haloNoteState;

    @SerializedName("halonotedetail")
    @Param(description = "What happened to the Halo note, for example dry run: nothing sent (a Root Admin only)")
    private String haloNoteDetail;

    @SerializedName("halonotetext")
    @Param(description = "The text sent to Halo, or the text a dry run would have sent (a Root Admin only)")
    private String haloNoteText;

    @SerializedName("haloticketid")
    @Param(description = "Halo ticket the note went to (a Root Admin only)")
    private Long haloTicketId;

    @SerializedName("halosent")
    @Param(description = "When the note was sent (a Root Admin only)")
    private Date haloSent;

    public RecoveryLabReportResponse() {
        setObjectName("recoverylabreport");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setHaloClientId(Long v) {
        this.haloClientId = v;
    }

    public void setHaloClientName(String v) {
        this.haloClientName = v;
    }

    public void setRunId(String v) {
        this.runId = v;
    }

    public void setVerificationJobId(String v) {
        this.verificationJobId = v;
    }

    public void setVerificationJobName(String v) {
        this.verificationJobName = v;
    }

    public void setPeriod(String v) {
        this.period = v;
    }

    public void setTrigger(String v) {
        this.trigger = v;
    }

    public void setResult(String v) {
        this.result = v;
    }

    public void setSummary(String v) {
        this.summary = v;
    }

    public void setSha256(String v) {
        this.sha256 = v;
    }

    public void setSize(Long v) {
        this.size = v;
    }

    public void setObjectKey(String v) {
        this.objectKey = v;
    }

    public void setStorage(String v) {
        this.storage = v;
    }

    public void setGenerated(Date v) {
        this.generated = v;
    }

    public void setHaloNoteState(String v) {
        this.haloNoteState = v;
    }

    public void setHaloNoteDetail(String v) {
        this.haloNoteDetail = v;
    }

    public void setHaloNoteText(String v) {
        this.haloNoteText = v;
    }

    public void setHaloTicketId(Long v) {
        this.haloTicketId = v;
    }

    public void setHaloSent(Date v) {
        this.haloSent = v;
    }
}
