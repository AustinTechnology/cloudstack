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
package org.apache.cloudstack.halopsa.core.sync;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.core.mapping.MappingServiceImpl;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.SyncContext;
import org.apache.cloudstack.halopsa.spi.SyncTask;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Stream {@code halo.clients}: refreshes {@code halo_client_cache} from {@code GET /Client} (3 calls for about 270 clients) and flags a mapped
 * Halo client that went inactive (alert, transition only). Reads only.
 */
public class ClientCacheSync implements SyncTask {
    public static final String STREAM = "halo.clients";

    private final HaloClient client;
    private final MappingServiceImpl mappings;
    private final HaloAlerts alerts;

    public ClientCacheSync(HaloClient client, MappingServiceImpl mappings, HaloAlerts alerts) {
        this.client = client;
        this.mappings = mappings;
        this.alerts = alerts;
    }

    @Override
    public void run(SyncContext ctx) {
        if (!client.isConfigured()) {
            return;
        }
        refresh();
    }

    /** Refreshes the cache; returns the number of clients read. */
    public int refresh() {
        // includeactive and includeinactive are both Client query parameters in the Halo swagger; the default list omits inactive clients
        Map<String, String> params = new java.util.LinkedHashMap<>();
        params.put("includeactive", "true");
        params.put("includeinactive", "true");
        PagedResult r = client.page("Client", params, "clients", 0, CallClass.POLL);
        Instant now = Instant.now();
        Map<Long, Boolean> inactive = new HashMap<>();
        for (JsonNode c : r.getRows()) {
            Long id = HaloJson.idOrNull(c, "id");
            if (id == null) {
                continue;
            }
            boolean off = c.path("inactive").asBoolean(false);
            inactive.put(id, off);
            HaloDb.update("INSERT INTO cloud.halo_client_cache (halo_client_id, name, inactive, toplevel_id, refreshed) VALUES (?,?,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE name = VALUES(name), inactive = VALUES(inactive), toplevel_id = VALUES(toplevel_id), refreshed = VALUES(refreshed)",
                    id, HaloJson.text(c, "name"), off, HaloJson.idOrNull(c, "toplevel_id"), now);
        }
        if (!r.isIncomplete()) {
            for (MappingRow m : mappings.allRows()) {
                if (m.isValidAt(now) && inactive.containsKey(m.getHaloClientId())) {
                    boolean off = inactive.get(m.getHaloClientId());
                    alerts.raiseOnTransition("client.inactive." + m.getHaloClientId(), off ? HaloAlerts.State.FAULT : HaloAlerts.State.OK,
                            "Mapped Halo client went inactive: " + m.getHaloClientId(),
                            "Halo client " + m.getHaloClientId() + " (" + m.getHaloClientName() + ") is now inactive but is still mapped (" + m.getUuid() + ").");
                }
            }
        }
        return r.getRows().size();
    }
}
