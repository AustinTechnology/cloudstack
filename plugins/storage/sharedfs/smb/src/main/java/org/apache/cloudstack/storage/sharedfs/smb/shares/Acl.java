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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The initial root permissions of a share (DESIGN 5): AD groups or users (name, DOMAIN\\name or SID) that get full control, change or read.
 * The agent resolves them to SIDs through winbind and only ever adds entries; the customer manages the rest from Explorer.
 */
public final class Acl {
    /** The group that gets full control when a share is created without any {@code fullcontrol} entry. */
    public static final String DEFAULT_FULL_CONTROL = "Domain Admins";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public final List<String> fullControl;
    public final List<String> change;
    public final List<String> read;

    public Acl(List<String> fullControl, List<String> change, List<String> read) {
        this.fullControl = List.copyOf(fullControl);
        this.change = List.copyOf(change);
        this.read = List.copyOf(read);
    }

    public static Acl defaults() {
        return new Acl(List.of(DEFAULT_FULL_CONTROL), List.of(), List.of());
    }

    /** The section of the desired state and the stored form: three lists keyed fullcontrol, change and read. */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fullcontrol", fullControl);
        m.put("change", change);
        m.put("read", read);
        return m;
    }

    public String toJson() {
        try {
            return MAPPER.writeValueAsString(toMap());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot render the ACL", e);
        }
    }

    /** Reads the stored form; a missing or unreadable value gives the defaults. */
    public static Acl fromJson(String json) {
        if (json == null || json.isBlank()) {
            return defaults();
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            return new Acl(list(n.get("fullcontrol")), list(n.get("change")), list(n.get("read")));
        } catch (JsonProcessingException e) {
            return defaults();
        }
    }

    private static List<String> list(JsonNode n) {
        List<String> out = new ArrayList<>();
        if (n != null && n.isArray()) {
            for (JsonNode e : n) {
                out.add(e.asText());
            }
        }
        return out;
    }
}
