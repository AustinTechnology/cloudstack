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

/** A VBR that Recovery Labs restores from (DESIGN 3.1). The password is write-only. */
public class RecoveryLabSourceResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the source")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the source")
    private String name;

    @SerializedName("kind")
    @Param(description = "vbr (Austin-managed VBR) or cc_recovery (a recovery VBR over a Cloud Connect repository copy)")
    private String kind;

    @SerializedName("url")
    @Param(description = "VBR REST URL")
    private String url;

    @SerializedName("username")
    @Param(description = "VBR user name")
    private String username;

    @SerializedName("haspassword")
    @Param(description = "Whether a password is stored (it is never returned)")
    private Boolean hasPassword;

    @SerializedName("pveextensionid")
    @Param(description = "Veeam Proxmox plug-in extension id")
    private String pveExtensionId;

    @SerializedName("vspc")
    @Param(description = "Whether VSPC company lookup applies to this source")
    private Boolean vspc;

    @SerializedName("maxconcurrentrestores")
    @Param(description = "Restores the source may run at once")
    private Integer maxConcurrentRestores;

    @SerializedName("ccsite")
    @Param(description = "Cloud Connect site (cc_recovery only)")
    private String ccSite;

    @SerializedName("copymethod")
    @Param(description = "How the repository copy is made (cc_recovery only)")
    private String copyMethod;

    @SerializedName("copyrefreshed")
    @Param(description = "When the repository copy was last refreshed (cc_recovery only)")
    private Date copyRefreshed;

    @SerializedName("readiness")
    @Param(description = "Ready, Not ready or Unknown")
    private String readiness;

    @SerializedName("readinessdetail")
    @Param(description = "Why the source is not ready, or what was checked")
    private String readinessDetail;

    @SerializedName("lasttested")
    @Param(description = "When the source was last tested")
    private Date lastTested;

    @SerializedName("created")
    @Param(description = "When the source was added")
    private Date created;

    public RecoveryLabSourceResponse() {
        setObjectName("recoverylabsource");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setUrl(String v) {
        this.url = v;
    }

    public void setUsername(String v) {
        this.username = v;
    }

    public void setHasPassword(Boolean v) {
        this.hasPassword = v;
    }

    public void setPveExtensionId(String v) {
        this.pveExtensionId = v;
    }

    public void setVspc(Boolean v) {
        this.vspc = v;
    }

    public void setMaxConcurrentRestores(Integer v) {
        this.maxConcurrentRestores = v;
    }

    public void setCcSite(String v) {
        this.ccSite = v;
    }

    public void setCopyMethod(String v) {
        this.copyMethod = v;
    }

    public void setCopyRefreshed(Date v) {
        this.copyRefreshed = v;
    }

    public void setReadiness(String v) {
        this.readiness = v;
    }

    public void setReadinessDetail(String v) {
        this.readinessDetail = v;
    }

    public void setLastTested(Date v) {
        this.lastTested = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
