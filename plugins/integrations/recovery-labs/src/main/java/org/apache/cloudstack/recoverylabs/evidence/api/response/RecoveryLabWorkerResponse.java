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

/** A lab worker VM that takes the console screenshot and reads files from restored disks. The SSH private key is never returned: only the public key and the authorized_keys line. */
public class RecoveryLabWorkerResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the worker")
    private String id;

    @SerializedName("name")
    @Param(description = "Name of the worker")
    private String name;

    @SerializedName("host")
    @Param(description = "Host name or address the management server connects to")
    private String host;

    @SerializedName("port")
    @Param(description = "SSH port")
    private Integer port;

    @SerializedName("sshuser")
    @Param(description = "SSH user on the worker")
    private String sshUser;

    @SerializedName("publickey")
    @Param(description = "Public key the plugin generated for this worker")
    private String publicKey;

    @SerializedName("installline")
    @Param(description = "The authorized_keys line that restricts the key to the worker wrapper")
    private String installLine;

    @SerializedName("hasprivatekey")
    @Param(description = "Whether a private key is stored (it is never returned)")
    private Boolean hasPrivateKey;

    @SerializedName("hostkey")
    @Param(description = "The pinned SSH host key; empty until pinned")
    private String hostKey;

    @SerializedName("hostkeyfingerprint")
    @Param(description = "SHA256 fingerprint of the pinned host key, to compare with the worker")
    private String hostKeyFingerprint;

    @SerializedName("pyzsha256")
    @Param(description = "SHA-256 of the rl-worker.pyz the plugin allows")
    private String pyzSha256;

    @SerializedName("runningpyzsha256")
    @Param(description = "SHA-256 of the rl-worker.pyz the worker reported on its last test")
    private String runningPyzSha256;

    @SerializedName("state")
    @Param(description = "Pending, Ready, Limited (no offline extraction), Untrusted (pyz not allowed) or Failed")
    private String state;

    @SerializedName("lastresult")
    @Param(description = "Outcome of the last test")
    private String lastResult;

    @SerializedName("lasttested")
    @Param(description = "When the worker was last tested")
    private Date lastTested;

    @SerializedName("capabilities")
    @Param(description = "What the worker reported: tools, versions, pyz hash (JSON)")
    private String capabilities;

    @SerializedName("created")
    @Param(description = "When the worker was added")
    private Date created;

    public RecoveryLabWorkerResponse() {
        setObjectName("recoverylabworker");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setHost(String v) {
        this.host = v;
    }

    public void setPort(Integer v) {
        this.port = v;
    }

    public void setSshUser(String v) {
        this.sshUser = v;
    }

    public void setPublicKey(String v) {
        this.publicKey = v;
    }

    public void setInstallLine(String v) {
        this.installLine = v;
    }

    public void setHasPrivateKey(Boolean v) {
        this.hasPrivateKey = v;
    }

    public void setHostKey(String v) {
        this.hostKey = v;
    }

    public void setHostKeyFingerprint(String v) {
        this.hostKeyFingerprint = v;
    }

    public void setPyzSha256(String v) {
        this.pyzSha256 = v;
    }

    public void setRunningPyzSha256(String v) {
        this.runningPyzSha256 = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setLastResult(String v) {
        this.lastResult = v;
    }

    public void setLastTested(Date v) {
        this.lastTested = v;
    }

    public void setCapabilities(String v) {
        this.capabilities = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
