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
package org.apache.cloudstack.voice.pbx;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.crypt.DBEncryptionUtil;

/** JDBC over {@code cloud.voice_*}. Every statement uses an indexed column (EXPLAIN audit, DESIGN 1.1). */
public class JdbcPbxRepo implements PbxRepo {
    private static final String COLUMNS = "id, uuid, kind, name, vm_uuid, base_url, tls_sha256, api_client_id_enc, api_secret_enc, admin_password_enc, admin_username, trunk_id, version, "
            + "capacity_json, health, setup_state, setup_started, running_since, watchdog_stopped, last_sync";

    private static PbxRow map(Row r) {
        PbxRow p = new PbxRow();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.kind = r.str("kind");
        p.name = r.str("name");
        p.vmUuid = r.str("vm_uuid");
        p.baseUrl = r.str("base_url");
        p.tlsSha256 = r.str("tls_sha256");
        p.hasApiCredentials = r.str("api_client_id_enc") != null && r.str("api_secret_enc") != null;
        p.hasAdminPassword = r.str("admin_password_enc") != null;
        p.adminUsername = r.str("admin_username");
        p.trunkId = r.lng("trunk_id");
        p.version = r.str("version");
        p.capacityJson = r.str("capacity_json");
        p.health = r.str("health");
        p.setupState = r.str("setup_state");
        p.setupStarted = r.instant("setup_started");
        p.runningSince = r.instant("running_since");
        p.watchdogStopped = r.instant("watchdog_stopped");
        p.lastSync = r.instant("last_sync");
        return p;
    }

    private static PbxRow one(Row r) {
        return r == null ? null : map(r);
    }

    @Override
    public PbxRow find(String uuid) {
        return one(VoiceDb.queryOne("SELECT " + COLUMNS + " FROM cloud.voice_pbx WHERE uuid = ? AND removed IS NULL", uuid));
    }

    @Override
    public PbxRow findById(long id) {
        return one(VoiceDb.queryOne("SELECT " + COLUMNS + " FROM cloud.voice_pbx WHERE id = ? AND removed IS NULL", id));
    }

    @Override
    public PbxRow insertPending(String uuid, String name, String vmUuid) {
        Instant now = Instant.now();
        VoiceDb.insert("INSERT INTO cloud.voice_pbx (uuid, kind, name, vm_uuid, setup_state, setup_started, created) VALUES (?,?,?,?,?,?,?)",
                uuid, "yeastar_pse", name, vmUuid, PbxRow.PENDING, now, now);
        return find(uuid);
    }

    @Override
    public List<PbxRow> all() {
        List<PbxRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT " + COLUMNS + " FROM cloud.voice_pbx WHERE removed IS NULL ORDER BY name LIMIT 2000")) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public List<PbxRow> setupCandidates() {
        List<PbxRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT " + COLUMNS + " FROM cloud.voice_pbx WHERE kind = ? AND removed IS NULL AND vm_uuid IS NOT NULL "
                + "AND setup_state IN ('pending','running','failed','stopped_by_watchdog')", "yeastar_pse")) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public void setSetupState(String uuid, String state) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET setup_state = ? WHERE uuid = ?", state, uuid);
    }

    @Override
    public void setEndpoint(String uuid, String baseUrl, String tlsSha256) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET base_url = ?, tls_sha256 = ? WHERE uuid = ?", baseUrl, tlsSha256, uuid);
    }

    @Override
    public void setAdminPassword(String uuid, String plaintext) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET admin_password_enc = ?, admin_username = COALESCE(admin_username, 'admin') WHERE uuid = ?", DBEncryptionUtil.encrypt(plaintext), uuid);
    }

    @Override
    public void clearAdminPassword(String uuid) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET admin_password_enc = NULL WHERE uuid = ?", uuid);
    }

    @Override
    public String adminPassword(String uuid) {
        Row r = VoiceDb.queryOne("SELECT admin_password_enc FROM cloud.voice_pbx WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null || r.str("admin_password_enc") == null ? null : DBEncryptionUtil.decrypt(r.str("admin_password_enc"));
    }

    @Override
    public void setApiCredentials(String uuid, String clientId, String clientSecret) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET api_client_id_enc = ?, api_secret_enc = ? WHERE uuid = ?", DBEncryptionUtil.encrypt(clientId),
                DBEncryptionUtil.encrypt(clientSecret), uuid);
    }

    @Override
    public void setTrunk(String uuid, long trunkId) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET trunk_id = ? WHERE uuid = ?", trunkId, uuid);
    }

    @Override
    public void setVersion(String uuid, String version, String capacityJson) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET version = COALESCE(?, version), capacity_json = COALESCE(?, capacity_json) WHERE uuid = ?", version, capacityJson, uuid);
    }

    @Override
    public void setHealth(String uuid, String health, Instant lastSync) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET health = ?, last_sync = COALESCE(?, last_sync) WHERE uuid = ?", health, lastSync, uuid);
    }

    @Override
    public void setRunningSince(String uuid, Instant since) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET running_since = ? WHERE uuid = ?", since, uuid);
    }

    @Override
    public void setWatchdogStopped(String uuid, Instant at) {
        VoiceDb.update("UPDATE cloud.voice_pbx SET watchdog_stopped = ? WHERE uuid = ?", at, uuid);
    }

    @Override
    public String loadSpec(String uuid) {
        Row r = VoiceDb.queryOne("SELECT spec_json FROM cloud.voice_pbx_spec WHERE pbx_uuid = ?", uuid);
        return r == null ? null : r.str("spec_json");
    }

    @Override
    public void saveSpec(String uuid, String specJson) {
        VoiceDb.update("INSERT INTO cloud.voice_pbx_spec (pbx_uuid, spec_json, updated) VALUES (?,?,?) ON DUPLICATE KEY UPDATE spec_json = VALUES(spec_json), updated = VALUES(updated)",
                uuid, specJson, Instant.now());
    }

    @Override
    public void replaceExtensions(long pbxId, List<ExtRow> current, Instant seen) {
        for (ExtRow e : current) {
            VoiceDb.update("INSERT INTO cloud.voice_pbx_extension (uuid, pbx_id, pbx_ext_id, number, name, online, last_seen) VALUES (?,?,?,?,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE number = VALUES(number), name = VALUES(name), online = VALUES(online), last_seen = VALUES(last_seen)",
                    java.util.UUID.randomUUID().toString(), pbxId, e.pbxExtId, e.number, e.name, e.online ? 1 : 0, seen);
        }
        VoiceDb.update("DELETE FROM cloud.voice_pbx_extension WHERE pbx_id = ? AND last_seen < ?", pbxId, seen);
    }

    @Override
    public List<ExtRow> extensions(long pbxId) {
        List<ExtRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT pbx_ext_id, number, name, online, last_seen FROM cloud.voice_pbx_extension WHERE pbx_id = ? ORDER BY number LIMIT 5000", pbxId)) {
            out.add(new ExtRow(r.lng("pbx_ext_id", 0), r.str("number"), r.str("name"), r.integer("online", 0) == 1, r.instant("last_seen")));
        }
        return out;
    }

    @Override
    public int[] extensionCount(long pbxId) {
        Row r = VoiceDb.queryOne("SELECT COUNT(*) AS total, COALESCE(SUM(online), 0) AS up FROM cloud.voice_pbx_extension WHERE pbx_id = ?", pbxId);
        return r == null ? new int[2] : new int[] {(int) r.lng("total", 0), (int) r.lng("up", 0)};
    }

    @Override
    public int[] phoneCounts(long pbxId) {
        if (!VoiceDb.tableExists("voice_phone")) {
            return new int[2];
        }
        Row r = VoiceDb.queryOne("SELECT COUNT(*) AS total, COALESCE(SUM(reg_status LIKE 'Unreg%'), 0) AS down FROM cloud.voice_phone "
                + "WHERE pbx_id = ? AND removed IS NULL AND state = 'Active'", pbxId);
        return r == null ? new int[2] : new int[] {(int) r.lng("total", 0), (int) r.lng("down", 0)};
    }

    @Override
    public TrunkRef trunkRef(long trunkId) {
        if (!VoiceDb.tableExists("voice_trunk")) {
            return null;
        }
        Row r = VoiceDb.queryOne("SELECT id, uuid, provider_id, type, carrier_id, sip_user, alias FROM cloud.voice_trunk WHERE id = ? AND removed IS NULL", trunkId);
        if (r == null) {
            return null;
        }
        TrunkRef t = new TrunkRef();
        t.id = r.lng("id", 0);
        t.uuid = r.str("uuid");
        t.providerId = r.lng("provider_id", 0);
        t.type = r.str("type");
        t.carrierId = r.str("carrier_id");
        t.sipUser = r.str("sip_user");
        t.alias = r.str("alias");
        return t;
    }

    @Override
    public Long offeringId(String uuid) {
        if (StringUtils.isBlank(uuid) || !VoiceDb.tableExists("voice_offering")) {
            return null;
        }
        Row r = VoiceDb.queryOne("SELECT id FROM cloud.voice_offering WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : r.lng("id", 0);
    }
}
