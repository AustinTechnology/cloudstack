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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The would-deploy plan of one order: where it lands, the ordered steps, and what validation found. Stored as {@code halo_order.plan_json}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class OrderPlan {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Where the order's resources go. {@code newClient}: no domain is mapped yet, so the plan creates domain, account and mapping. */
    public static class ClientTarget {
        public boolean newClient;
        public boolean newDomain;
        public boolean newAccount;
        public Long mappingId;
        public Long domainId;
        public String domainUuid;
        public String domainName;
        public Long parentDomainId;
        public Long accountId;
        public String accountUuid;
        public String accountName;
    }

    public long salesOrderId;
    public long haloClientId;
    public String clientName;
    public ClientTarget client = new ClientTarget();
    public List<PlanStep> steps = new ArrayList<>();
    /** Blocking: the order cannot be approved while any remain. */
    public List<String> problems = new ArrayList<>();
    public List<String> warnings = new ArrayList<>();
    /** Component-line comparison and the billing impact preview (informational). */
    public Map<String, Object> billing = new LinkedHashMap<>();

    /** Hash of what would be done (client target and steps); warnings and the billing preview do not count. */
    @JsonIgnore
    public String fingerprint() {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("client", client);
            m.put("steps", steps);
            m.put("problems", problems);
            byte[] d = MessageDigest.getInstance("SHA-256").digest(MAPPER.writeValueAsString(m).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException | java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public String toJson() {
        try {
            return MAPPER.writeValueAsString(this);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static OrderPlan fromJson(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, OrderPlan.class);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Unreadable order plan: " + e.getMessage(), e);
        }
    }
}
