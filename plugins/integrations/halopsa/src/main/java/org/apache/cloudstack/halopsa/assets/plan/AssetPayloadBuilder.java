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
package org.apache.cloudstack.halopsa.assets.plan;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Builds the Halo asset body (a partial set-by-id update: only plugin-owned fields, DESIGN 6.2) and its change hash. The shape of
 * {@code fields:[{id,value}]} is the documented Device shape but has never been written against production (HALO-API-CONTRACT 2, Q5), so it lives
 * in this one class.
 */
public final class AssetPayloadBuilder {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The body and the hash that decides whether a later sync has anything to write. */
    public static class Built {
        public final ObjectNode asset;
        public final String hash;

        Built(ObjectNode asset, String hash) {
            this.asset = asset;
            this.hash = hash;
        }

        /** The request body as Halo wants it: a JSON array of one asset. */
        public String json() {
            return MAPPER.createArrayNode().add(asset).toString();
        }
    }

    private AssetPayloadBuilder() {
    }

    public static Built active(VmSnapshot vm, String serviceClass, long clientId, Long siteId, AssetTypeMap tm, Long existingId, Instant now) {
        Map<String, String> attrs = AssetAttributes.of(vm, serviceClass, now);
        ObjectNode o = MAPPER.createObjectNode();
        if (existingId != null) {
            o.put("id", existingId);
        }
        if (tm.assetTypeId != null) {
            o.put("assettype_id", tm.assetTypeId);
        }
        o.put("client_id", clientId);
        if (siteId != null) {
            o.put("site_id", siteId);
        }
        o.put("inventory_number", vm.uuid);
        o.put("key_field", vm.uuid);
        o.put("inactive", false);
        ArrayNode fields = o.putArray("fields");
        boolean keyWritten = false;
        for (Map.Entry<String, Long> e : tm.fieldMap.entrySet()) {
            String v = attrs.get(e.getKey());
            if (v == null) {
                continue;
            }
            fields.addObject().put("id", e.getValue()).put("value", v);
            if (tm.keyFieldId != null && tm.keyFieldId.equals(e.getValue())) {
                keyWritten = true;
            }
        }
        if (tm.keyFieldId != null && !keyWritten) {
            fields.addObject().put("id", tm.keyFieldId).put("value", vm.uuid);
        }
        return new Built(o, hash(attrs, tm, clientId, siteId, false));
    }

    /** Inactivation payload: nothing but the flag and the inactive status. Never a delete. */
    public static ObjectNode inactive(long haloAssetId, AssetTypeMap tm) {
        ObjectNode o = MAPPER.createObjectNode();
        o.put("id", haloAssetId);
        o.put("inactive", true);
        if (tm.inactiveStatusId != null) {
            o.put("status_id", tm.inactiveStatusId);
        }
        return o;
    }

    static String hash(Map<String, String> attrs, AssetTypeMap tm, long clientId, Long siteId, boolean inactive) {
        TreeMap<String, String> sorted = new TreeMap<>(attrs);
        sorted.remove(AssetAttributes.LAST_SYNCED);
        StringBuilder b = new StringBuilder();
        b.append("type=").append(tm.assetTypeId).append(";client=").append(clientId).append(";site=").append(siteId).append(";inactive=").append(inactive);
        b.append(";fields=").append(new TreeMap<>(tm.fieldMap)).append(";key=").append(tm.keyFieldId);
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            b.append('\n').append(e.getKey()).append('=').append(e.getValue());
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte x : d) {
                hex.append(String.format("%02x", x));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
