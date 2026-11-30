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
package org.apache.cloudstack.voice.phones;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;

/** {@code voice_phone} over {@link VoiceDb}. Every statement uses the mac, uuid or pbx_id keys; the lists are small (one row per deskphone). */
public class JdbcPhoneStore implements PhoneRow.Store {
    private static PhoneRow map(Row r) {
        PhoneRow p = new PhoneRow();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.mac = r.str("mac");
        p.vendor = r.str("vendor");
        p.model = r.str("model");
        p.firmware = r.str("firmware");
        p.templateName = r.str("template_name");
        p.pbxId = r.lng("pbx_id");
        p.pbxPhoneId = r.lng("pbx_phone_id");
        p.extNumber = r.str("ext_number");
        p.extName = r.str("ext_name");
        p.method = r.str("provisioning_method");
        p.regStatus = r.str("reg_status");
        p.state = r.str("state");
        p.missedPolls = r.integer("missed_polls", 0);
        p.firstSeen = r.instant("first_seen");
        p.lastSeen = r.instant("last_seen");
        p.removed = r.instant("removed");
        return p;
    }

    @Override
    public PhoneRow byUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_phone WHERE uuid = ?", uuid);
        return r == null ? null : map(r);
    }

    @Override
    public PhoneRow byMac(String mac) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_phone WHERE mac = ?", mac);
        return r == null ? null : map(r);
    }

    @Override
    public List<PhoneRow> all(boolean includeRemoved) {
        List<PhoneRow> out = new ArrayList<>();
        List<Row> rows = includeRemoved ? VoiceDb.query("SELECT * FROM cloud.voice_phone ORDER BY mac")
                : VoiceDb.query("SELECT * FROM cloud.voice_phone WHERE state IN ('Active', 'Missing') ORDER BY mac");
        for (Row r : rows) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public List<PhoneRow> ofPbx(long pbxId) {
        List<PhoneRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_phone WHERE pbx_id = ?", pbxId)) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public void insert(PhoneRow p) {
        p.id = VoiceDb.insert("INSERT INTO cloud.voice_phone (uuid, mac, vendor, model, firmware, template_name, pbx_id, pbx_phone_id, ext_number, ext_name, provisioning_method, reg_status, "
                + "state, missed_polls, first_seen, last_seen, removed) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", p.uuid, p.mac, p.vendor, p.model, p.firmware, p.templateName, p.pbxId,
                p.pbxPhoneId, p.extNumber, p.extName, p.method, p.regStatus, p.state, p.missedPolls, p.firstSeen, p.lastSeen, p.removed);
    }

    @Override
    public void update(PhoneRow p) {
        VoiceDb.update("UPDATE cloud.voice_phone SET vendor = ?, model = ?, firmware = ?, template_name = ?, pbx_id = ?, pbx_phone_id = ?, ext_number = ?, ext_name = ?, "
                + "provisioning_method = ?, reg_status = ?, state = ?, missed_polls = ?, last_seen = ?, removed = ? WHERE id = ?", p.vendor, p.model, p.firmware, p.templateName, p.pbxId,
                p.pbxPhoneId, p.extNumber, p.extName, p.method, p.regStatus, p.state, p.missedPolls, p.lastSeen, p.removed, p.id);
    }

    private static PhoneRow.PendingMove move(Row r) {
        return new PhoneRow.PendingMove(r.str("uuid"), r.str("resource_uuid"), r.instant("started"), r.str("state"));
    }

    @Override
    public List<PhoneRow.PendingMove> pendingMoves(Instant since) {
        List<PhoneRow.PendingMove> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT uuid, resource_uuid, started, state FROM cloud.voice_job WHERE state IN ('Running', 'TimedOut') AND started > ? AND kind = 'phone-move'", since)) {
            out.add(move(r));
        }
        return out;
    }

    @Override
    public PhoneRow.PendingMove pendingMove(String jobUuid) {
        Row r = VoiceDb.queryOne("SELECT uuid, resource_uuid, started, state FROM cloud.voice_job WHERE uuid = ? AND kind = 'phone-move'", jobUuid);
        return r == null ? null : move(r);
    }
}
