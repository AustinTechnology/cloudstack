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
package org.apache.cloudstack.halopsa.core;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.client.HaloConnection;

import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * {@code halo_provider} access. The client secret is stored encrypted ({@code DBEncryptionUtil}) and is write-only: it is decrypted only
 * to build a {@link HaloConnection} and is never returned by an API or logged. v1 enforces one enabled provider.
 */
public class ProviderStore {
    private static final long CACHE_MS = 30_000L;

    private volatile HaloConnection cached;
    private volatile long cachedAt;
    private volatile boolean cacheValid;

    /** A provider as shown to callers (no secret). */
    public static class Provider {
        public long id;
        public String uuid;
        public String name;
        public String baseUrl;
        public String authUrl;
        public String tenant;
        public String clientId;
        public String scope;
        public boolean enabled;
        public Instant created;
        public Instant updated;
        public boolean hasWebhookSecret;
    }

    private static Provider toProvider(Row r) {
        Provider p = new Provider();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.name = r.str("name");
        p.baseUrl = r.str("base_url");
        p.authUrl = r.str("auth_url");
        p.tenant = r.str("tenant");
        p.clientId = r.str("client_id");
        p.scope = r.str("scope");
        p.enabled = r.bool("enabled");
        p.created = r.instant("created");
        p.updated = r.instant("updated");
        p.hasWebhookSecret = r.str("webhook_secret") != null;
        return p;
    }

    public List<Row> rows(String uuid) {
        return uuid == null ? HaloDb.query("SELECT * FROM cloud.halo_provider WHERE removed IS NULL ORDER BY id")
                : HaloDb.query("SELECT * FROM cloud.halo_provider WHERE removed IS NULL AND uuid = ?", uuid);
    }

    public java.util.ArrayList<Provider> list(String uuid) {
        java.util.ArrayList<Provider> out = new java.util.ArrayList<>();
        for (Row r : rows(uuid)) {
            out.add(toProvider(r));
        }
        return out;
    }

    public Provider find(String uuid) {
        List<Provider> l = list(uuid);
        return l.isEmpty() ? null : l.get(0);
    }

    /** The enabled provider's id, or null. */
    public Long enabledId() {
        Row r = HaloDb.queryOne("SELECT id FROM cloud.halo_provider WHERE removed IS NULL AND enabled = 1 ORDER BY id LIMIT 1");
        return r == null ? null : r.lng("id");
    }

    /** Connection for the enabled provider, cached for 30 s; null when there is none. */
    public HaloConnection enabledConnection() {
        long now = System.currentTimeMillis();
        if (cacheValid && now - cachedAt < CACHE_MS) {
            return cached;
        }
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_provider WHERE removed IS NULL AND enabled = 1 ORDER BY id LIMIT 1");
        cached = r == null ? null : connection(r);
        cachedAt = now;
        cacheValid = true;
        return cached;
    }

    /** Connection for the stored provider with this uuid (even if disabled), or null. */
    public HaloConnection connectionOf(String uuid) {
        List<Row> rows = rows(uuid);
        return rows.isEmpty() ? null : connection(rows.get(0));
    }

    private static HaloConnection connection(Row r) {
        return new HaloConnection(r.str("base_url"), r.str("auth_url"), r.str("tenant"), r.str("client_id"),
                DBEncryptionUtil.decrypt(r.str("client_secret")), r.str("scope"));
    }

    public void invalidate() {
        cacheValid = false;
    }

    public Provider add(String name, String baseUrl, String authUrl, String tenant, String clientId, String secret, String scope, boolean enabled) {
        if (enabled && enabledId() != null) {
            throw new CloudRuntimeException("Only one HaloPSA provider can be enabled in this version; disable or delete the existing one first");
        }
        String uuid = UUID.randomUUID().toString();
        HaloDb.insert("INSERT INTO cloud.halo_provider (uuid, name, base_url, auth_url, tenant, client_id, client_secret, scope, enabled, created) VALUES (?,?,?,?,?,?,?,?,?,?)",
                uuid, name, baseUrl, authUrl, tenant, clientId, DBEncryptionUtil.encrypt(secret), scope, enabled, Instant.now());
        invalidate();
        return find(uuid);
    }

    /** Null arguments leave the field unchanged. A blank secret leaves the stored secret unchanged. */
    public Provider update(String uuid, String name, String baseUrl, String authUrl, String tenant, String clientId, String secret, String scope, Boolean enabled) {
        Provider cur = find(uuid);
        if (cur == null) {
            throw new CloudRuntimeException("HaloPSA provider not found");
        }
        if (Boolean.TRUE.equals(enabled) && !cur.enabled) {
            Long other = enabledId();
            if (other != null && other != cur.id) {
                throw new CloudRuntimeException("Only one HaloPSA provider can be enabled in this version");
            }
        }
        HaloDb.update("UPDATE cloud.halo_provider SET name = COALESCE(?, name), base_url = COALESCE(?, base_url), auth_url = COALESCE(?, auth_url), tenant = COALESCE(?, tenant), "
                + "client_id = COALESCE(?, client_id), client_secret = COALESCE(?, client_secret), scope = COALESCE(?, scope), enabled = COALESCE(?, enabled), updated = ? WHERE uuid = ? AND removed IS NULL",
                name, baseUrl, authUrl, tenant, clientId, secret == null || secret.isEmpty() ? null : DBEncryptionUtil.encrypt(secret), scope, enabled, Instant.now(), uuid);
        invalidate();
        return find(uuid);
    }

    public void delete(String uuid) {
        HaloDb.update("UPDATE cloud.halo_provider SET removed = ?, enabled = 0 WHERE uuid = ? AND removed IS NULL", Instant.now(), uuid);
        invalidate();
    }
}
