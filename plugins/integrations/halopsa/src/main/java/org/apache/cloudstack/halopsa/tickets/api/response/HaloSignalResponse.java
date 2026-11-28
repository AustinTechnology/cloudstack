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
package org.apache.cloudstack.halopsa.tickets.api.response;

import java.util.Date;
import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;
import org.apache.cloudstack.api.BaseResponse;

public class HaloSignalResponse extends BaseResponse {
    @SerializedName("created")
    @Param(description = "When it was evaluated")
    private Date created;

    @SerializedName("source")
    @Param(description = "alert, event, plugin")
    private String source;

    @SerializedName("sourceid")
    @Param(description = "Alert or event id")
    private String sourceId;

    @SerializedName("name")
    @Param(description = "Alert name or event type")
    private String name;

    @SerializedName("subject")
    @Param(description = "Subject")
    private String subject;

    @SerializedName("dedupekey")
    @Param(description = "Dedupe key")
    private String dedupeKey;

    @SerializedName("rule")
    @Param(description = "Rule name")
    private String rule;

    @SerializedName("outcome")
    @Param(description = "What became of it")
    private String outcome;

    @SerializedName("detail")
    @Param(description = "Detail")
    private String detail;

    public HaloSignalResponse() {
        setObjectName("halosignal");
    }

    public Date getCreated() {
        return created;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getSourceId() {
        return sourceId;
    }

    public void setSourceId(String sourceId) {
        this.sourceId = sourceId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public void setDedupeKey(String dedupeKey) {
        this.dedupeKey = dedupeKey;
    }

    public String getRule() {
        return rule;
    }

    public void setRule(String rule) {
        this.rule = rule;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }
}
