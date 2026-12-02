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
package org.apache.cloudstack.recoverylabs.evidence.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** One stored artefact of a run: a console screenshot, a file proof or the manifest. The hash stays after the object is purged. */
public class RecoveryLabEvidenceResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the evidence")
    private String id;

    @SerializedName("runid")
    @Param(description = "ID of the run")
    private String runId;

    @SerializedName("verificationjobid")
    @Param(description = "ID of the verification job")
    private String verificationJobId;

    @SerializedName("verificationjobname")
    @Param(description = "Name of the verification job")
    private String verificationJobName;

    @SerializedName("domainid")
    @Param(description = "ID of the customer domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the customer domain")
    private String domain;

    @SerializedName("vmname")
    @Param(description = "VM the artefact belongs to; empty for run-level artefacts such as the manifest")
    private String vmName;

    @SerializedName("kind")
    @Param(description = "screenshot, file, manifest or report")
    private String kind;

    @SerializedName("name")
    @Param(description = "Name of the artefact")
    private String name;

    @SerializedName("path")
    @Param(description = "File path inside the guest (file proofs)")
    private String path;

    @SerializedName("sha256")
    @Param(description = "SHA-256 of the stored object")
    private String sha256;

    @SerializedName("filesha256")
    @Param(description = "SHA-256 of the whole file (file proofs, which keep only the first 4 KiB by default)")
    private String fileSha256;

    @SerializedName("size")
    @Param(description = "Size of the stored object in bytes")
    private Long size;

    @SerializedName("filesize")
    @Param(description = "Size of the file in the guest (file proofs)")
    private Long fileSize;

    @SerializedName("contenttype")
    @Param(description = "Content type of the stored object")
    private String contentType;

    @SerializedName("method")
    @Param(description = "How it was obtained: rfb, offline-rbd, offline-qcow2, qga or flr")
    private String method;

    @SerializedName("source")
    @Param(description = "In words: from the restored VM disk, from the running guest, or from restore point, not from restored VM")
    private String source;

    @SerializedName("blank")
    @Param(description = "The screenshot is all one colour: the console showed nothing")
    private Boolean blank;

    @SerializedName("meta")
    @Param(description = "Everything the collector recorded (JSON)")
    private String meta;

    @SerializedName("captured")
    @Param(description = "When it was captured")
    private Date captured;

    @SerializedName("purged")
    @Param(description = "When the object was purged at the end of retention; the hash is kept")
    private Date purged;

    @SerializedName("objectkey")
    @Param(description = "Key of the object in the evidence bucket")
    private String objectKey;

    public RecoveryLabEvidenceResponse() {
        setObjectName("recoverylabevidence");
    }

    public void setId(String v) {
        this.id = v;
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

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setVmName(String v) {
        this.vmName = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setPath(String v) {
        this.path = v;
    }

    public void setSha256(String v) {
        this.sha256 = v;
    }

    public void setFileSha256(String v) {
        this.fileSha256 = v;
    }

    public void setSize(Long v) {
        this.size = v;
    }

    public void setFileSize(Long v) {
        this.fileSize = v;
    }

    public void setContentType(String v) {
        this.contentType = v;
    }

    public void setMethod(String v) {
        this.method = v;
    }

    public void setSource(String v) {
        this.source = v;
    }

    public void setBlank(Boolean v) {
        this.blank = v;
    }

    public void setMeta(String v) {
        this.meta = v;
    }

    public void setCaptured(Date v) {
        this.captured = v;
    }

    public void setPurged(Date v) {
        this.purged = v;
    }

    public void setObjectKey(String v) {
        this.objectKey = v;
    }
}
