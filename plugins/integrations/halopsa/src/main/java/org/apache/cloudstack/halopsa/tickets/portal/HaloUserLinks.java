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
package org.apache.cloudstack.halopsa.tickets.portal;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;

/** Maps a CloudStack user to a Halo user of a client by exact (case-insensitive) email, cached in {@code halo_user_link} for a day. A miss is cached too. */
class HaloUserLinks {
    private static final Duration TTL = Duration.ofHours(24);
    private final HaloClient client;

    HaloUserLinks(HaloClient client) {
        this.client = client;
    }

    static String emailOf(long userId) {
        Row u = HaloDb.queryOne("SELECT email FROM cloud.user WHERE id = ?", userId);
        return u == null ? null : StringUtils.trimToNull(u.str("email"));
    }

    Optional<Long> find(long userId, long haloClientId) {
        Row u = HaloDb.queryOne("SELECT uuid, email FROM cloud.user WHERE id = ?", userId);
        if (u == null) {
            return Optional.empty();
        }
        Row cached = HaloDb.queryOne("SELECT halo_user_id, refreshed FROM cloud.halo_user_link WHERE cs_user_uuid = ? AND halo_client_id = ?", u.str("uuid"), haloClientId);
        if (cached != null && cached.instant("refreshed").plus(TTL).isAfter(Instant.now())) {
            return Optional.ofNullable(cached.lng("halo_user_id"));
        }
        String email = StringUtils.trimToNull(u.str("email"));
        Long found = null;
        if (email != null) {
            try {
                Map<String, String> p = new HashMap<>();
                p.put("client_id", Long.toString(haloClientId));
                p.put("search", email);
                p.put("pageinate", "true");
                p.put("page_no", "1");
                p.put("page_size", "50");
                JsonNode r = client.get("Users", p, CallClass.INTERACTIVE);
                JsonNode rows = r == null ? null : r.isArray() ? r : r.get("users");
                if (rows != null) {
                    for (JsonNode n : rows) {
                        if (email.equalsIgnoreCase(HaloJson.text(n, "emailaddress"))) {
                            found = HaloJson.idOrNull(n, "id");
                            break;
                        }
                    }
                }
            } catch (HaloApiException e) {
                return Optional.ofNullable(cached == null ? null : cached.lng("halo_user_id"));
            }
        }
        HaloDb.update("INSERT INTO cloud.halo_user_link (cs_user_uuid, halo_client_id, halo_user_id, matched_by, refreshed) VALUES (?,?,?,'email',?) "
                + "ON DUPLICATE KEY UPDATE halo_user_id = VALUES(halo_user_id), refreshed = VALUES(refreshed)", u.str("uuid"), haloClientId, found, Instant.now());
        return Optional.ofNullable(found);
    }
}
