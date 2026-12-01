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
package org.apache.cloudstack.voice.numbers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.commons.lang3.StringUtils;

/**
 * The numbers tables (DESIGN 1.3): trunks, DIDs, the dated DID to rating-trunk table, dialplans, IPND locations and call flows. Plain JDBC through
 * {@link VoiceDb}; every statement is a constant so the EXPLAIN audit can extract it. No password is ever read or written here.
 *
 * <p>Removal follows the sync rule (DESIGN 3.1): an object missing from a carrier list is only marked after two consecutive misses.</p>
 */
public class NumbersStore {
    public static final int MISSES_BEFORE_REMOVAL = 2;
    private static final Instant EPOCH = Instant.parse("1970-01-01T00:00:00Z");

    // ---------------------------------------------------------------- rows

    public static class TrunkRow {
        public long id;
        public String uuid;
        public long providerId;
        public String type;
        public String carrierId;
        public String sipUser;
        public String alias;
        public String cid;
        public String subnets;
        public String ipAuth;
        public Integer channelLimit;
        public String geoip;
        public String teamsDomain;
        public String teamsTenant;
        public String parentSipUser;
        public String regState;
        public String regAgent;
        public Instant regChecked;
        public Instant regSince;
        public String state;
        public Instant lastSeen;

        /** The assignment key (core, DESIGN 12.2 item 3): the SIP user, or the carrier id for a Teams product. */
        public String key() {
            return sipUser != null ? sipUser : carrierId;
        }
    }

    public static class DidRow {
        public long id;
        public String uuid;
        public long providerId;
        public String number;
        public int rangeSize;
        public String kind;
        public String alias;
        public String ipndLocationId;
        public String status;
        public String firstDestination;
        public String destinationsJson;
        public Instant destinationsRead;
        public Instant lastSeen;
    }

    public static class DialplanRow {
        public long id;
        public String uuid;
        public long providerId;
        public String carrierId;
        public String name;
        public boolean active;
        public String destinationsJson;
        public Instant destinationsRead;
        /** False when the dialplan holds targets the destination editor cannot write back (RINGALL, ANSWER, PLAYBACK). */
        public boolean editable = true;
    }

    public static class IpndRow {
        public long id;
        public String uuid;
        public long providerId;
        public String carrierId;
        public String name;
        public String address;
        public String missingFields;
        /** CloudStack-only nbn LocID (DESIGN 21.2); never sent to OTW. */
        public String locId;
        public String locSource;
        public Instant locMatchedAt;
        /** The structured service address from OTW's record, as JSON (prefix {@code service_} removed). */
        public String addressJson;
        public String contactName;
        public String contactNumber;
        public String listCode;
        public Instant carrierUpdated;
        public String uploadErrors;
        public Instant lastDetail;
        /** Bulk match: {@code auto}, {@code pick} or {@code none}, with the candidates as JSON. */
        public String matchState;
        public String matchJson;
    }

    public static class CallFlowRow {
        public long id;
        public String uuid;
        public long providerId;
        public String carrierId;
        public String name;
        public String assignedNumbers;
        public String activeVersion;
    }

    static TrunkRow trunk(Row r) {
        TrunkRow t = new TrunkRow();
        t.id = r.lng("id", 0);
        t.uuid = r.str("uuid");
        t.providerId = r.lng("provider_id", 0);
        t.type = r.str("type");
        t.carrierId = r.str("carrier_id");
        t.sipUser = r.str("sip_user");
        t.alias = r.str("alias");
        t.cid = r.str("cid_number");
        t.subnets = r.str("subnets");
        t.ipAuth = r.str("ip_auth");
        t.channelLimit = r.get("channel_limit") == null ? null : r.integer("channel_limit", 0);
        t.geoip = r.str("geoip");
        t.teamsDomain = r.str("teams_domain");
        t.teamsTenant = r.str("teams_tenant");
        t.parentSipUser = r.str("parent_sip_user");
        t.regState = r.str("reg_state");
        t.regAgent = r.str("reg_user_agent");
        t.regChecked = r.instant("reg_checked");
        t.regSince = r.instant("reg_since");
        t.state = r.str("state");
        t.lastSeen = r.instant("last_seen");
        return t;
    }

    static DidRow did(Row r) {
        DidRow d = new DidRow();
        d.id = r.lng("id", 0);
        d.uuid = r.str("uuid");
        d.providerId = r.lng("provider_id", 0);
        d.number = r.str("number");
        d.rangeSize = r.integer("range_size", 1);
        d.kind = r.str("kind");
        d.alias = r.str("alias");
        d.ipndLocationId = r.str("ipnd_location_id");
        d.status = r.str("status");
        d.firstDestination = r.str("first_destination");
        d.destinationsJson = r.str("destinations_json");
        d.destinationsRead = r.instant("destinations_read");
        d.lastSeen = r.instant("last_seen");
        return d;
    }

    static DialplanRow dialplan(Row r) {
        DialplanRow d = new DialplanRow();
        d.id = r.lng("id", 0);
        d.uuid = r.str("uuid");
        d.providerId = r.lng("provider_id", 0);
        d.carrierId = r.str("carrier_id");
        d.name = r.str("name");
        d.active = r.bool("active");
        d.destinationsJson = r.str("destinations_json");
        d.destinationsRead = r.instant("destinations_read");
        d.editable = r.get("editable") == null || r.bool("editable");
        return d;
    }

    static IpndRow ipnd(Row r) {
        IpndRow l = new IpndRow();
        l.id = r.lng("id", 0);
        l.uuid = r.str("uuid");
        l.providerId = r.lng("provider_id", 0);
        l.carrierId = r.str("carrier_id");
        l.name = r.str("name");
        l.address = r.str("formatted_address");
        l.missingFields = r.str("missing_fields");
        l.locId = r.str("loc_id");
        l.locSource = r.str("loc_source");
        l.locMatchedAt = r.instant("loc_matched_at");
        l.addressJson = r.str("address_json");
        l.contactName = r.str("contact_name");
        l.contactNumber = r.str("contact_number");
        l.listCode = r.str("list_code");
        l.carrierUpdated = r.instant("carrier_updated");
        l.uploadErrors = r.str("upload_errors");
        l.lastDetail = r.instant("last_detail");
        l.matchState = r.str("match_state");
        l.matchJson = r.str("match_json");
        return l;
    }

    static CallFlowRow callFlow(Row r) {
        CallFlowRow c = new CallFlowRow();
        c.id = r.lng("id", 0);
        c.uuid = r.str("uuid");
        c.providerId = r.lng("provider_id", 0);
        c.carrierId = r.str("carrier_id");
        c.name = r.str("name");
        c.assignedNumbers = r.str("assigned_numbers");
        c.activeVersion = r.str("active_version");
        return c;
    }

    // ---------------------------------------------------------------- trunks

    public List<TrunkRow> trunks() {
        List<TrunkRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_trunk WHERE removed IS NULL ORDER BY type, COALESCE(sip_user, carrier_id)")) {
            out.add(trunk(r));
        }
        return out;
    }

    public TrunkRow trunkByUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_trunk WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : trunk(r);
    }

    public TrunkRow trunkById(long id) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_trunk WHERE id = ? AND removed IS NULL", id);
        return r == null ? null : trunk(r);
    }

    /** A trunk by id even when it has been removed: a call made before the trunk was deleted still resolves its offering. */
    public TrunkRow trunkByIdAny(long id) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_trunk WHERE id = ?", id);
        return r == null ? null : trunk(r);
    }

    public TrunkRow trunkBySipUser(String sipUser) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_trunk WHERE sip_user = ? AND removed IS NULL ORDER BY id DESC LIMIT 1", sipUser);
        return r == null ? null : trunk(r);
    }

    public TrunkRow trunkByCarrier(long providerId, String type, String carrierId) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_trunk WHERE provider_id = ? AND type = ? AND carrier_id = ? AND removed IS NULL", providerId, type, carrierId);
        return r == null ? null : trunk(r);
    }

    /** Inserts a trunk seen at the carrier, or revives a removed row of the same key. */
    public TrunkRow insertTrunk(TrunkRow t) {
        String uuid = StringUtils.defaultIfBlank(t.uuid, UUID.randomUUID().toString());
        Instant now = Instant.now();
        VoiceDb.update("INSERT INTO cloud.voice_trunk (uuid, provider_id, type, carrier_id, sip_user, alias, cid_number, subnets, ip_auth, channel_limit, geoip, teams_domain, teams_tenant, "
                + "parent_sip_user, state, last_seen, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE alias = VALUES(alias), cid_number = VALUES(cid_number), "
                + "subnets = VALUES(subnets), ip_auth = VALUES(ip_auth), channel_limit = VALUES(channel_limit), geoip = VALUES(geoip), teams_domain = VALUES(teams_domain), "
                + "teams_tenant = VALUES(teams_tenant), parent_sip_user = VALUES(parent_sip_user), state = VALUES(state), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL",
                uuid, t.providerId, t.type, t.carrierId, t.sipUser, trim(t.alias, 128), trim(t.cid, 32), trim(t.subnets, 512), trim(t.ipAuth, 512), t.channelLimit, trim(t.geoip, 128),
                trim(t.teamsDomain, 255), trim(t.teamsTenant, 255), trim(t.parentSipUser, 32), StringUtils.defaultIfBlank(t.state, "Active"), now, now);
        return trunkByCarrier(t.providerId, t.type, t.carrierId);
    }

    public void updateTrunk(long id, String alias, String cid, String subnets, String ipAuth, Integer channelLimit, String geoip, String state, String teamsDomain) {
        VoiceDb.update("UPDATE cloud.voice_trunk SET alias = ?, cid_number = ?, subnets = ?, ip_auth = ?, channel_limit = ?, geoip = ?, state = COALESCE(?, state), "
                + "teams_domain = COALESCE(?, teams_domain), miss_count = 0, last_seen = ? WHERE id = ?",
                trim(alias, 128), trim(cid, 32), trim(subnets, 512), trim(ipAuth, 512), channelLimit, trim(geoip, 128), state, trim(teamsDomain, 255), Instant.now(), id);
    }

    public void setTrunkRegistration(long id, String state, String agent, Instant checked, Instant since) {
        VoiceDb.update("UPDATE cloud.voice_trunk SET reg_state = ?, reg_user_agent = ?, reg_checked = ?, reg_since = ? WHERE id = ?", state, trim(agent, 128), checked, since, id);
    }

    public void removeTrunk(long id) {
        VoiceDb.update("UPDATE cloud.voice_trunk SET state = 'Removed', removed = ? WHERE id = ?", Instant.now(), id);
    }

    public void touchTrunk(long id) {
        VoiceDb.update("UPDATE cloud.voice_trunk SET miss_count = 0, last_seen = ? WHERE id = ?", Instant.now(), id);
    }

    /** Counts a miss for a trunk of {@code type} that was absent from the carrier list; returns true when it reached the removal threshold. */
    public boolean missTrunk(long id) {
        VoiceDb.update("UPDATE cloud.voice_trunk SET miss_count = miss_count + 1 WHERE id = ? AND removed IS NULL", id);
        Row r = VoiceDb.queryOne("SELECT miss_count FROM cloud.voice_trunk WHERE id = ?", id);
        if (r != null && r.integer("miss_count", 0) >= MISSES_BEFORE_REMOVAL) {
            removeTrunk(id);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- DIDs

    public List<DidRow> dids() {
        List<DidRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_did WHERE removed IS NULL ORDER BY number")) {
            out.add(did(r));
        }
        return out;
    }

    public DidRow didByUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_did WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : did(r);
    }

    public DidRow didByNumber(String number) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_did WHERE number = ? AND removed IS NULL ORDER BY id DESC LIMIT 1", number);
        return r == null ? null : did(r);
    }

    /** The DID row that covers a dialled number: the exact number, else the longest range pattern ({@code 6186170507#}) it falls in. */
    public DidRow didCovering(String number) {
        DidRow exact = didByNumber(number);
        if (exact != null) {
            return exact;
        }
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_did WHERE is_range = 1 AND removed IS NULL AND ? LIKE CONCAT(TRIM(TRAILING '#' FROM number), '%') "
                + "ORDER BY LENGTH(number) DESC LIMIT 1", number);
        return r == null ? null : did(r);
    }

    public List<DidRow> didsWithFirstDestination(String firstDestination) {
        List<DidRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_did WHERE first_destination = ? AND removed IS NULL ORDER BY number", firstDestination)) {
            out.add(did(r));
        }
        return out;
    }

    public DidRow upsertDid(long providerId, String number, int rangeSize, String kind, String alias, String ipndLocationId, String status, String firstDestination) {
        String uuid = UUID.randomUUID().toString();
        Instant now = Instant.now();
        VoiceDb.update("INSERT INTO cloud.voice_did (uuid, provider_id, number, range_size, is_range, kind, alias, ipnd_location_id, status, first_destination, last_seen, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) "
                + "ON DUPLICATE KEY UPDATE range_size = VALUES(range_size), is_range = VALUES(is_range), kind = VALUES(kind), alias = VALUES(alias), "
                + "ipnd_location_id = COALESCE(VALUES(ipnd_location_id), ipnd_location_id), status = VALUES(status), first_destination = VALUES(first_destination), miss_count = 0, "
                + "last_seen = VALUES(last_seen), removed = NULL",
                uuid, providerId, number, rangeSize, number.endsWith("#"), kind, trim(alias, 128), ipndLocationId, trim(status, 32), trim(firstDestination, 255), now, now);
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_did WHERE provider_id = ? AND number = ?", providerId, number);
        return r == null ? null : did(r);
    }

    public void saveDestinations(long didId, String json, String firstDestination) {
        VoiceDb.update("UPDATE cloud.voice_did SET destinations_json = ?, destinations_read = ?, first_destination = COALESCE(?, first_destination) WHERE id = ?", json, Instant.now(), trim(firstDestination, 255), didId);
    }

    public void setDidAlias(long didId, String alias) {
        VoiceDb.update("UPDATE cloud.voice_did SET alias = ? WHERE id = ?", trim(alias, 128), didId);
    }

    public void setDidIpnd(long didId, String locationId) {
        VoiceDb.update("UPDATE cloud.voice_did SET ipnd_location_id = ? WHERE id = ?", locationId, didId);
    }

    public void removeDid(long id) {
        VoiceDb.update("UPDATE cloud.voice_did SET removed = ? WHERE id = ?", Instant.now(), id);
    }

    public boolean missDid(long id) {
        VoiceDb.update("UPDATE cloud.voice_did SET miss_count = miss_count + 1 WHERE id = ? AND removed IS NULL", id);
        Row r = VoiceDb.queryOne("SELECT miss_count FROM cloud.voice_did WHERE id = ?", id);
        if (r != null && r.integer("miss_count", 0) >= MISSES_BEFORE_REMOVAL) {
            removeDid(id);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- DID to rating trunk (dated)

    /** The open rating-trunk row of a DID: {@code [exists, trunkId or null]}. */
    public Long[] openDidTrunk(long didId) {
        Row r = VoiceDb.queryOne("SELECT trunk_id FROM cloud.voice_did_trunk WHERE did_id = ? AND valid_to IS NULL ORDER BY valid_from DESC LIMIT 1", didId);
        return r == null ? null : new Long[] {r.lng("trunk_id")};
    }

    /**
     * Records the rating trunk of a DID. No change when the open row already names it. The first row of a DID starts at the epoch, so a call
     * from before the number was first seen still resolves; later changes start now and close the previous row.
     */
    public boolean setDidTrunk(long didId, Long trunkId) {
        Long[] open = openDidTrunk(didId);
        Instant now = Instant.now();
        if (open != null) {
            if (java.util.Objects.equals(open[0], trunkId)) {
                return false;
            }
            VoiceDb.update("UPDATE cloud.voice_did_trunk SET valid_to = ? WHERE did_id = ? AND valid_to IS NULL", now, didId);
        }
        VoiceDb.update("INSERT INTO cloud.voice_did_trunk (did_id, trunk_id, valid_from) VALUES (?,?,?)", didId, trunkId, open == null ? EPOCH : now);
        return true;
    }

    public Long didTrunkAt(long didId, Instant instant) {
        Row r = VoiceDb.queryOne("SELECT trunk_id FROM cloud.voice_did_trunk WHERE did_id = ? AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?) ORDER BY valid_from DESC LIMIT 1", didId, instant, instant);
        return r == null ? null : r.lng("trunk_id");
    }

    /** The numbers whose open rating-trunk row names the trunk. */
    public List<String> numbersOnTrunk(long trunkId) {
        List<String> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT d.number FROM cloud.voice_did_trunk dt JOIN cloud.voice_did d ON d.id = dt.did_id WHERE dt.trunk_id = ? AND dt.valid_to IS NULL AND d.removed IS NULL ORDER BY d.number", trunkId)) {
            out.add(r.str("number"));
        }
        return out;
    }

    // ---------------------------------------------------------------- dialplans

    public List<DialplanRow> dialplans() {
        List<DialplanRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_dialplan WHERE removed IS NULL ORDER BY name")) {
            out.add(dialplan(r));
        }
        return out;
    }

    public DialplanRow dialplanByUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_dialplan WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : dialplan(r);
    }

    public DialplanRow dialplanByCarrier(long providerId, String carrierId) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_dialplan WHERE provider_id = ? AND carrier_id = ? AND removed IS NULL", providerId, carrierId);
        return r == null ? null : dialplan(r);
    }

    public DialplanRow dialplanByCarrierId(String carrierId) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_dialplan WHERE carrier_id = ? AND removed IS NULL ORDER BY id DESC LIMIT 1", carrierId);
        return r == null ? null : dialplan(r);
    }

    public DialplanRow upsertDialplan(long providerId, String carrierId, String name, boolean active) {
        return upsertDialplan(providerId, carrierId, name, active, null);
    }

    /** {@code presetUuid} lets a create job name the dialplan before the carrier has allocated its id. */
    public DialplanRow upsertDialplan(long providerId, String carrierId, String name, boolean active, String presetUuid) {
        Instant now = Instant.now();
        VoiceDb.update("INSERT INTO cloud.voice_dialplan (uuid, provider_id, carrier_id, name, active, last_seen, created) VALUES (?,?,?,?,?,?,?) "
                + "ON DUPLICATE KEY UPDATE name = VALUES(name), active = VALUES(active), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL",
                StringUtils.defaultIfBlank(presetUuid, UUID.randomUUID().toString()), providerId, carrierId, trim(name, 255), active, now, now);
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_dialplan WHERE provider_id = ? AND carrier_id = ?", providerId, carrierId);
        return r == null ? null : dialplan(r);
    }

    public void saveDialplanDestinations(long id, String json, boolean editable) {
        VoiceDb.update("UPDATE cloud.voice_dialplan SET destinations_json = ?, destinations_read = ?, editable = ? WHERE id = ?", json, Instant.now(), editable, id);
    }

    public void removeDialplan(long id) {
        VoiceDb.update("UPDATE cloud.voice_dialplan SET removed = ? WHERE id = ?", Instant.now(), id);
    }

    public boolean missDialplan(long id) {
        VoiceDb.update("UPDATE cloud.voice_dialplan SET miss_count = miss_count + 1 WHERE id = ? AND removed IS NULL", id);
        Row r = VoiceDb.queryOne("SELECT miss_count FROM cloud.voice_dialplan WHERE id = ?", id);
        if (r != null && r.integer("miss_count", 0) >= MISSES_BEFORE_REMOVAL) {
            removeDialplan(id);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- IPND locations

    public List<IpndRow> ipndLocations() {
        List<IpndRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_ipnd_location WHERE removed IS NULL ORDER BY name")) {
            out.add(ipnd(r));
        }
        return out;
    }

    public IpndRow ipndByUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_ipnd_location WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : ipnd(r);
    }

    public IpndRow ipndByCarrier(String carrierId) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_ipnd_location WHERE carrier_id = ? AND removed IS NULL ORDER BY id DESC LIMIT 1", carrierId);
        return r == null ? null : ipnd(r);
    }

    public IpndRow upsertIpnd(long providerId, String carrierId, String name, String address, String missing) {
        return upsertIpnd(providerId, carrierId, name, address, missing, UUID.randomUUID().toString());
    }

    /** As above with the uuid a new row gets (a create keys its job and History on it before the carrier id is known). */
    public IpndRow upsertIpnd(long providerId, String carrierId, String name, String address, String missing, String uuid) {
        Instant now = Instant.now();
        VoiceDb.update("INSERT INTO cloud.voice_ipnd_location (uuid, provider_id, carrier_id, name, formatted_address, missing_fields, last_seen, created) VALUES (?,?,?,?,?,?,?,?) "
                + "ON DUPLICATE KEY UPDATE name = VALUES(name), formatted_address = VALUES(formatted_address), missing_fields = VALUES(missing_fields), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL",
                uuid, providerId, carrierId, trim(name, 255), trim(address, 512), trim(missing, 255), now, now);
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_ipnd_location WHERE provider_id = ? AND carrier_id = ?", providerId, carrierId);
        return r == null ? null : ipnd(r);
    }

    public void saveIpndDetail(long id, String addressJson, String contactName, String contactNumber, String listCode, Instant carrierUpdated, String uploadErrors) {
        VoiceDb.update("UPDATE cloud.voice_ipnd_location SET address_json = ?, contact_name = ?, contact_number = ?, list_code = ?, carrier_updated = ?, upload_errors = ?, "
                + "last_detail = ? WHERE id = ?", addressJson, trim(contactName, 80), trim(contactNumber, 20), StringUtils.left(listCode, 2), carrierUpdated, uploadErrors, Instant.now(), id);
    }

    public void setIpndLocId(long id, String locId, String source, Long userId) {
        VoiceDb.update("UPDATE cloud.voice_ipnd_location SET loc_id = ?, loc_source = ?, loc_matched_at = ?, loc_matched_by = ?, match_state = NULL, match_json = NULL WHERE id = ?",
                locId, locId == null ? null : source, locId == null ? null : Instant.now(), locId == null ? null : userId, id);
    }

    public void setIpndMatch(long id, String state, String json) {
        VoiceDb.update("UPDATE cloud.voice_ipnd_location SET match_state = ?, match_json = ? WHERE id = ?", state, json, id);
    }

    public void removeIpnd(long id) {
        VoiceDb.update("UPDATE cloud.voice_ipnd_location SET removed = ? WHERE id = ?", Instant.now(), id);
    }

    public List<DidRow> didsAtIpnd(String carrierId) {
        List<DidRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_did WHERE ipnd_location_id = ? AND removed IS NULL ORDER BY number", carrierId)) {
            out.add(did(r));
        }
        return out;
    }

    /** Geographic numbers (not 13/1300/1800, which need no IPND address) with no emergency location. */
    public List<DidRow> didsWithoutIpnd() {
        List<DidRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_did WHERE (ipnd_location_id IS NULL OR ipnd_location_id = '') AND removed IS NULL "
                + "AND (kind IS NULL OR kind NOT IN ('13','1300','1800')) ORDER BY number")) {
            out.add(did(r));
        }
        return out;
    }

    public boolean missIpnd(long id) {
        VoiceDb.update("UPDATE cloud.voice_ipnd_location SET miss_count = miss_count + 1 WHERE id = ? AND removed IS NULL", id);
        Row r = VoiceDb.queryOne("SELECT miss_count FROM cloud.voice_ipnd_location WHERE id = ?", id);
        if (r != null && r.integer("miss_count", 0) >= MISSES_BEFORE_REMOVAL) {
            VoiceDb.update("UPDATE cloud.voice_ipnd_location SET removed = ? WHERE id = ?", Instant.now(), id);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- call flows

    public List<CallFlowRow> callFlows() {
        List<CallFlowRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_callflow WHERE removed IS NULL ORDER BY name")) {
            out.add(callFlow(r));
        }
        return out;
    }

    public CallFlowRow callFlowByCarrierId(String carrierId) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_callflow WHERE carrier_id = ? AND removed IS NULL ORDER BY id DESC LIMIT 1", carrierId);
        return r == null ? null : callFlow(r);
    }

    public CallFlowRow upsertCallFlow(long providerId, String carrierId, String name, String assigned, String activeVersion) {
        Instant now = Instant.now();
        VoiceDb.update("INSERT INTO cloud.voice_callflow (uuid, provider_id, carrier_id, name, assigned_numbers, active_version, last_seen, created) VALUES (?,?,?,?,?,?,?,?) "
                + "ON DUPLICATE KEY UPDATE name = VALUES(name), assigned_numbers = VALUES(assigned_numbers), active_version = VALUES(active_version), miss_count = 0, last_seen = VALUES(last_seen), removed = NULL",
                UUID.randomUUID().toString(), providerId, carrierId, trim(name, 255), trim(assigned, 2048), trim(activeVersion, 64), now, now);
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_callflow WHERE provider_id = ? AND carrier_id = ?", providerId, carrierId);
        return r == null ? null : callFlow(r);
    }

    public boolean missCallFlow(long id) {
        VoiceDb.update("UPDATE cloud.voice_callflow SET miss_count = miss_count + 1 WHERE id = ? AND removed IS NULL", id);
        Row r = VoiceDb.queryOne("SELECT miss_count FROM cloud.voice_callflow WHERE id = ?", id);
        if (r != null && r.integer("miss_count", 0) >= MISSES_BEFORE_REMOVAL) {
            VoiceDb.update("UPDATE cloud.voice_callflow SET removed = ? WHERE id = ?", Instant.now(), id);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- offering of a trunk (rating lane table, optional)

    /** Name and uuid of the offering in force now for a trunk, or null when the rating lane's tables are not installed or the trunk has none. */
    public String[] currentOffering(long trunkId) {
        if (!VoiceDb.tableExists("voice_trunk_offering") || !VoiceDb.tableExists("voice_offering")) {
            return null;
        }
        Row r = VoiceDb.queryOne("SELECT o.uuid AS ouuid, o.name AS oname FROM cloud.voice_trunk_offering t JOIN cloud.voice_offering o ON o.id = t.offering_id "
                + "WHERE t.trunk_id = ? AND t.valid_from <= ? AND (t.valid_to IS NULL OR t.valid_to > ?) ORDER BY t.valid_from DESC LIMIT 1", trunkId, Instant.now(), Instant.now());
        return r == null ? null : new String[] {r.str("ouuid"), r.str("oname")};
    }

    static String trim(String s, int max) {
        return s == null ? null : StringUtils.abbreviate(s, max);
    }
}
