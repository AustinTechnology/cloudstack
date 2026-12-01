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
package org.apache.cloudstack.voice.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;

/** Carrier accounts. The password is encrypted with {@code DBEncryptionUtil}, write-only, and never returned to a client. */
public class ProviderStore {
    public static final String DEFAULT_OTW_URL = "https://portal.overthewire.com.au";

    /** A provider as shown to callers (no secret). */
    public static class Provider {
        public long id;
        public String uuid;
        public String name;
        public String type;
        public String accountRef;
        public String netsipAccount;
        public String baseUrl;
        public String username;
        public boolean hasPassword;
        public boolean enabled;
        public Instant lastOk;
        public String lastError;
        public Instant created;
    }

    static Provider toProvider(Row r) {
        Provider p = new Provider();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.name = r.str("name");
        p.type = r.str("type");
        p.accountRef = r.str("account_ref");
        p.netsipAccount = r.str("netsip_account");
        p.baseUrl = r.str("base_url");
        p.username = r.str("username");
        p.hasPassword = r.str("password_enc") != null;
        p.enabled = r.bool("enabled");
        p.lastOk = r.instant("last_ok");
        p.lastError = r.str("last_error");
        p.created = r.instant("created");
        return p;
    }

    public List<Provider> list(String uuid) {
        List<Row> rows = uuid == null ? VoiceDb.query("SELECT * FROM cloud.voice_provider WHERE removed IS NULL ORDER BY id")
                : VoiceDb.query("SELECT * FROM cloud.voice_provider WHERE removed IS NULL AND uuid = ?", uuid);
        List<Provider> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(toProvider(r));
        }
        return out;
    }

    public Provider find(String uuid) {
        List<Provider> l = list(uuid);
        return l.isEmpty() ? null : l.get(0);
    }

    /** The provider with its password decrypted, for building a session. Null when unknown. */
    public VoiceProvider load(long id) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_provider WHERE removed IS NULL AND id = ?", id);
        return r == null ? null : decrypted(r);
    }

    public VoiceProvider loadByUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_provider WHERE removed IS NULL AND uuid = ?", uuid);
        return r == null ? null : decrypted(r);
    }

    /** Ids of the enabled providers: the targets of the OTW streams. */
    public List<Long> enabledIds() {
        List<Long> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT id FROM cloud.voice_provider WHERE removed IS NULL AND enabled = 1 ORDER BY id")) {
            out.add(r.lng("id", 0));
        }
        return out;
    }

    static VoiceProvider decrypted(Row r) {
        VoiceProvider p = new VoiceProvider();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.name = r.str("name");
        p.type = r.str("type");
        p.accountRef = r.str("account_ref");
        p.netsipAccount = r.str("netsip_account");
        p.baseUrl = r.str("base_url");
        p.username = r.str("username");
        p.enabled = r.bool("enabled");
        String enc = r.str("password_enc");
        p.setPassword(enc == null ? null : DBEncryptionUtil.decrypt(enc));
        return p;
    }

    private static void validate(String type, String baseUrl) {
        if (type != null && !"otw".equals(type)) {
            throw new CloudRuntimeException("Unsupported carrier type '" + type + "'; only otw is available");
        }
        if (baseUrl != null && !baseUrl.startsWith("https://")) {
            throw new CloudRuntimeException("The carrier base URL must be https");
        }
    }

    public Provider add(String name, String type, String accountRef, String netsipAccount, String baseUrl, String username, String password,
            boolean enabled) {
        String t = StringUtils.defaultIfBlank(type, "otw");
        String url = StringUtils.defaultIfBlank(baseUrl, DEFAULT_OTW_URL);
        validate(t, url);
        if (StringUtils.isAnyBlank(name, accountRef, username, password)) {
            throw new CloudRuntimeException("name, accountref, username and password are required");
        }
        String uuid = UUID.randomUUID().toString();
        VoiceDb.insert("INSERT INTO cloud.voice_provider (uuid, name, type, account_ref, netsip_account, base_url, username, password_enc, enabled, created) VALUES (?,?,?,?,?,?,?,?,?,?)",
                uuid, name, t, accountRef, StringUtils.trimToNull(netsipAccount), url.replaceAll("/+$", ""), username, DBEncryptionUtil.encrypt(password), enabled, Instant.now());
        return find(uuid);
    }

    /** Null arguments leave the field unchanged. A blank password leaves the stored password unchanged. */
    public Provider update(String uuid, String name, String accountRef, String netsipAccount, String baseUrl, String username, String password,
            Boolean enabled) {
        if (find(uuid) == null) {
            throw new CloudRuntimeException("Voice provider not found");
        }
        validate(null, baseUrl);
        VoiceDb.update("UPDATE cloud.voice_provider SET name = COALESCE(?, name), account_ref = COALESCE(?, account_ref), netsip_account = COALESCE(?, netsip_account), "
                + "base_url = COALESCE(?, base_url), username = COALESCE(?, username), password_enc = COALESCE(?, password_enc), enabled = COALESCE(?, enabled) WHERE uuid = ? AND removed IS NULL",
                name, accountRef, netsipAccount, baseUrl == null ? null : baseUrl.replaceAll("/+$", ""), username,
                StringUtils.isEmpty(password) ? null : DBEncryptionUtil.encrypt(password), enabled, uuid);
        return find(uuid);
    }

    public void delete(String uuid) {
        VoiceDb.update("UPDATE cloud.voice_provider SET removed = ?, enabled = 0 WHERE uuid = ? AND removed IS NULL", Instant.now(), uuid);
    }

    public void markResult(long id, boolean ok, String error) {
        if (ok) {
            VoiceDb.update("UPDATE cloud.voice_provider SET last_ok = ?, last_error = NULL WHERE id = ?", Instant.now(), id);
        } else {
            VoiceDb.update("UPDATE cloud.voice_provider SET last_error = ? WHERE id = ?", StringUtils.abbreviate(error, 1000), id);
        }
    }
}
