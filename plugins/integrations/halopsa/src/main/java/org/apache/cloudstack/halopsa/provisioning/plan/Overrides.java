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

import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * What an administrator supplied with {@code updateHaloOrderPlan}; it survives a re-plan. JSON such as
 * {@code {"domainname":"Acme","accountname":"acme","lines":{"12":{"name":"web01","template":"Ubuntu 24.04"}}}}. Top level keys: {@code domainuuid} (an existing domain
 * of the client), {@code domainname}, {@code accountname}, {@code parentdomainid}. {@code lines} maps a Halo line id to {@code key=value} parameters that win over the line text.
 */
public class Overrides {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public final Map<String, String> top = new LinkedHashMap<>();
    public final Map<String, Map<String, String>> lines = new LinkedHashMap<>();

    public Map<String, String> forLine(long lineId) {
        Map<String, String> m = lines.get(String.valueOf(lineId));
        return m == null ? new LinkedHashMap<>() : m;
    }

    public static Overrides fromJson(String json) {
        Overrides o = new Overrides();
        if (json == null || json.trim().isEmpty()) {
            return o;
        }
        try {
            Map<String, Object> m = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() { });
            for (Map.Entry<String, Object> e : m.entrySet()) {
                if ("lines".equals(e.getKey())) {
                    if (!(e.getValue() instanceof Map)) {
                        throw new IllegalArgumentException("lines must be an object keyed by Halo line id");
                    }
                    for (Map.Entry<?, ?> l : ((Map<?, ?>) e.getValue()).entrySet()) {
                        Map<String, String> p = new LinkedHashMap<>();
                        if (!(l.getValue() instanceof Map)) {
                            throw new IllegalArgumentException("lines." + l.getKey() + " must be an object of parameters");
                        }
                        for (Map.Entry<?, ?> kv : ((Map<?, ?>) l.getValue()).entrySet()) {
                            p.put(String.valueOf(kv.getKey()).toLowerCase(java.util.Locale.ROOT), String.valueOf(kv.getValue()));
                        }
                        o.lines.put(String.valueOf(l.getKey()), p);
                    }
                } else {
                    o.top.put(e.getKey().toLowerCase(java.util.Locale.ROOT), String.valueOf(e.getValue()));
                }
            }
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Overrides must be a JSON object: " + e.getMessage());
        }
        return o;
    }

    /** A copy with {@code more} applied on top (its values win, line parameters merge). */
    public Overrides merge(Overrides more) {
        Overrides o = new Overrides();
        o.top.putAll(top);
        o.top.putAll(more.top);
        for (Map.Entry<String, Map<String, String>> e : lines.entrySet()) {
            o.lines.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
        }
        for (Map.Entry<String, Map<String, String>> e : more.lines.entrySet()) {
            o.lines.computeIfAbsent(e.getKey(), k -> new LinkedHashMap<>()).putAll(e.getValue());
        }
        return o;
    }

    public String toJson() {
        try {
            Map<String, Object> m = new LinkedHashMap<>(top);
            if (!lines.isEmpty()) {
                m.put("lines", lines);
            }
            return MAPPER.writeValueAsString(m);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
