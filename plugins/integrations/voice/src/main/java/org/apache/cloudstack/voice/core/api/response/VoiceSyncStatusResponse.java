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

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** State of one sync stream for one target */
public class VoiceSyncStatusResponse extends BaseResponse {
    @SerializedName("stream")
    @Param(description = "Stream")
    private String stream;

    @SerializedName("targetid")
    @Param(description = "Provider or PBX id, 0 for a global stream")
    private Long targetId;

    @SerializedName("lastrun")
    @Param(description = "Last run")
    private Date lastRun;

    @SerializedName("lastok")
    @Param(description = "Last success")
    private Date lastOk;

    @SerializedName("lasterror")
    @Param(description = "Last error")
    private String lastError;

    @SerializedName("consecutivefailures")
    @Param(description = "Failures in a row")
    private Integer consecutiveFailures;

    public VoiceSyncStatusResponse() {
        setObjectName("voicesyncstatus");
    }

    public void setStream(String v) {
        this.stream = v;
    }

    public void setTargetId(Long v) {
        this.targetId = v;
    }

    public void setLastRun(Date v) {
        this.lastRun = v;
    }

    public void setLastOk(Date v) {
        this.lastOk = v;
    }

    public void setLastError(String v) {
        this.lastError = v;
    }

    public void setConsecutiveFailures(Integer v) {
        this.consecutiveFailures = v;
    }
}
