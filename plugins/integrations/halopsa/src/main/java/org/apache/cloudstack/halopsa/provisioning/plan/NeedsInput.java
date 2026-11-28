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
package org.apache.cloudstack.halopsa.provisioning.plan;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;

/** A field an administrator must supply with {@code updateHaloOrderPlan} before the order can be planned. */
public class NeedsInput {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String field;
    public String reason;

    public NeedsInput() {
    }

    public NeedsInput(String field, String reason) {
        this.field = field;
        this.reason = reason;
    }

    public static String toJson(List<NeedsInput> l) {
        try {
            return MAPPER.writeValueAsString(l);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static List<NeedsInput> fromJson(String json) {
        if (json == null || json.isEmpty()) {
            return new java.util.ArrayList<>();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<List<NeedsInput>>() { });
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
