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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import java.util.HashMap;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The per-share part of the agent's status JSON (contract with the samba lane, DESIGN 5 as built): {@code "shares": [{"name", "state": "ok"|"error",
 * "usedBytes", "quotaBytes", "error"}]}. Core stores the status as the server's {@code last_status_json}; this reads the share entries out of it.
 * A status that cannot be read has no entries.
 */
public final class ShareStatus {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** What the agent reported for one share. */
    public static final class Entry {
        public final String name;
        public final boolean ok;
        public final Long usedBytes;
        public final Long quotaBytes;
        public final String error;

        Entry(String name, boolean ok, Long usedBytes, Long quotaBytes, String error) {
            this.name = name;
            this.ok = ok;
            this.usedBytes = usedBytes;
            this.quotaBytes = quotaBytes;
            this.error = error;
        }
    }

    private final Map<String, Entry> byName = new HashMap<>();

    private ShareStatus() {
    }

    public static ShareStatus parse(String json) {
        ShareStatus st = new ShareStatus();
        if (json == null || json.isBlank()) {
            return st;
        }
        try {
            JsonNode shares = MAPPER.readTree(json).get("shares");
            if (shares != null && shares.isArray()) {
                for (JsonNode n : shares) {
                    if (n.hasNonNull("name")) {
                        String state = n.path("state").asText("ok");
                        st.byName.put(n.get("name").asText().toLowerCase(), new Entry(n.get("name").asText(), "ok".equalsIgnoreCase(state),
                                n.hasNonNull("usedBytes") ? n.get("usedBytes").asLong() : null, n.hasNonNull("quotaBytes") ? n.get("quotaBytes").asLong() : null,
                                n.hasNonNull("error") ? n.get("error").asText() : null));
                    }
                }
            }
        } catch (JsonProcessingException e) {
            // an unreadable status reports no shares; the caller decides what that means
            return new ShareStatus();
        }
        return st;
    }

    public Entry get(String shareName) {
        return byName.get(shareName.toLowerCase());
    }
}
