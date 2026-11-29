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
package org.apache.cloudstack.halopsa.assets.model;

import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Row of {@code halo_asset_type_map}: the human-created Halo asset type and which Halo field takes which CloudStack attribute (DESIGN Q6, 6.2). */
public class AssetTypeMap {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public Long assetTypeId;
    public Long keyFieldId;
    public Long inactiveStatusId;
    public boolean enabled;
    /** CloudStack attribute name (see {@code AssetAttributes}) to Halo asset field id. */
    public Map<String, Long> fieldMap = new LinkedHashMap<>();

    /** True when a plan can name the target type; without it creates are planned but blocked. */
    public boolean isConfigured() {
        return enabled && assetTypeId != null && assetTypeId > 0;
    }

    public static Map<String, Long> parseFieldMap(String json) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            if (!n.isObject()) {
                throw new IllegalArgumentException("The field map must be a JSON object of attribute to Halo field id");
            }
            n.fields().forEachRemaining(e -> {
                if (!e.getValue().canConvertToLong()) {
                    throw new IllegalArgumentException("Field id of " + e.getKey() + " must be a number");
                }
                out.put(e.getKey(), e.getValue().asLong());
            });
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("The field map is not valid JSON: " + e.getMessage());
        }
        return out;
    }

    public String fieldMapJson() {
        try {
            return MAPPER.writeValueAsString(fieldMap);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
