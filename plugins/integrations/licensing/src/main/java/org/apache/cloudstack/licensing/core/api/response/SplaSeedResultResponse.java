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
package org.apache.cloudstack.licensing.core.api.response;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

/** One line of a catalogue import */
public class SplaSeedResultResponse extends BaseResponse {
    @SerializedName("kind")
    @Param(description = "product or exemption")
    private String kind;

    @SerializedName("key")
    @Param(description = "Product key or exemption subject")
    private String productKey;

    @SerializedName("action")
    @Param(description = "created, would create or skipped")
    private String action;

    @SerializedName("detail")
    @Param(description = "Detail")
    private String detail;

    public SplaSeedResultResponse() {
        setObjectName("splaseedresult");
    }

    public void setKind(String v) {
        this.kind = v;
    }

    public void setProductKey(String v) {
        this.productKey = v;
    }

    public void setAction(String v) {
        this.action = v;
    }

    public void setDetail(String v) {
        this.detail = v;
    }
}
