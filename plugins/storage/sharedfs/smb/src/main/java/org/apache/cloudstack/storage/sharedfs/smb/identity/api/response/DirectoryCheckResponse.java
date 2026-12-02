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
package org.apache.cloudstack.storage.sharedfs.smb.identity.api.response;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** One check of a directory test. */
public class DirectoryCheckResponse extends BaseResponse {
    @SerializedName("name")
    @Param(description = "The check: dns.srv, tcp.<port>, time.skew, ldap.ping or join.secure_channel")
    private String name;

    @SerializedName("target")
    @Param(description = "The domain controller the check was made against, if any")
    private String target;

    @SerializedName("passed")
    @Param(description = "Whether the check passed")
    private boolean passed;

    @SerializedName("detail")
    @Param(description = "What the file server saw")
    private String detail;

    @SerializedName("fix")
    @Param(description = "What to change when the check failed")
    private String fix;

    public DirectoryCheckResponse() {
        setObjectName("check");
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setTarget(String v) {
        this.target = v;
    }

    public void setPassed(boolean v) {
        this.passed = v;
    }

    public void setDetail(String v) {
        this.detail = v;
    }

    public void setFix(String v) {
        this.fix = v;
    }
}
