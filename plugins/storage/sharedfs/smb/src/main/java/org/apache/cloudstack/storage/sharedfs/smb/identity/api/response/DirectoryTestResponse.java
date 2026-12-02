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

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** The result of testFileServerDomain. */
public class DirectoryTestResponse extends BaseResponse {
    @SerializedName("fileserverid")
    @Param(description = "ID of the file server")
    private String fileServerId;

    @SerializedName("passed")
    @Param(description = "True when every check passed")
    private boolean passed;

    @SerializedName("summary")
    @Param(description = "One line: how many checks failed and which")
    private String summary;

    @SerializedName("directorystate")
    @Param(description = "The directory state after the test: not_joined, joining, joined, degraded, unreachable or failed")
    private String directoryState;

    @SerializedName("checks")
    @Param(description = "The checks, each with a plain-English fix when it failed", responseObject = DirectoryCheckResponse.class)
    private List<DirectoryCheckResponse> checks = new ArrayList<>();

    public DirectoryTestResponse() {
        setObjectName("directorytest");
    }

    public void setFileServerId(String v) {
        this.fileServerId = v;
    }

    public void setPassed(boolean v) {
        this.passed = v;
    }

    public void setSummary(String v) {
        this.summary = v;
    }

    public void setDirectoryState(String v) {
        this.directoryState = v;
    }

    public void addCheck(DirectoryCheckResponse c) {
        checks.add(c);
    }
}
