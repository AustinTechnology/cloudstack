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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.commons.lang3.StringUtils;

/**
 * The inventory poll of one PBX (DESIGN 7.5): upsert every phone of {@code phone/search} by MAC, record status transitions in History, and
 * age out phones that stopped appearing (two missed polls: Missing; 7 days later: Removed). A poll that fails changes nothing, so a PBX that
 * is unreachable never makes its phones Missing. No per-phone alert is raised: only History, to stay quiet when a phone is unplugged.
 */
public class PhoneInventory {
    public static final String EVENT_DISCOVERED = "VOICE.PHONE.DISCOVERED";
    public static final String EVENT_STATUS = "VOICE.PHONE.STATUS";
    public static final String EVENT_PBX = "VOICE.PHONE.PBX.CHANGED";
    public static final String EVENT_MISSING = "VOICE.PHONE.MISSING";
    public static final String EVENT_AUTO_REMOVED = "VOICE.PHONE.AUTOREMOVED";
    public static final int MISSING_AFTER_POLLS = 2;
    public static final Duration REMOVED_AFTER = Duration.ofDays(7);
    /** {@code phone/get} (one call per phone) is only needed for the provisioning method; a pass reads at most this many. */
    static final int MAX_DETAIL_READS = 20;

    private final PhoneRow.Store store;
    private final HistoryService history;
    private final Clock clock;

    public PhoneInventory(PhoneRow.Store store, HistoryService history, Clock clock) {
        this.store = store;
        this.history = history;
        this.clock = clock;
    }

    public void reconcile(long pbxId, YeastarPhones pbx) {
        List<YeastarPhones.PhoneRec> recs = pbx.search(null);
        Instant now = clock.instant();
        Set<String> seen = new HashSet<>();
        int details = 0;
        for (YeastarPhones.PhoneRec rec : recs) {
            if (rec.mac == null) {
                continue;
            }
            seen.add(rec.mac);
            PhoneRow p = store.byMac(rec.mac);
            boolean fresh = p == null;
            if (fresh) {
                p = new PhoneRow();
                p.uuid = UUID.randomUUID().toString();
                p.mac = rec.mac;
                p.firstSeen = now;
            }
            String oldStatus = p.regStatus;
            Long oldPbx = p.pbxId;
            boolean wasGone = !fresh && !PhoneRow.ACTIVE.equals(p.state);
            if (StringUtils.isBlank(p.method) && details < MAX_DETAIL_READS) {
                details++;
                try {
                    p.method = pbx.get(rec.id).method;
                } catch (RuntimeException e) {
                    // the method is cosmetic; try again on the next pass
                    p.method = null;
                }
            }
            p.vendor = rec.vendor != null ? rec.vendor : p.vendor;
            p.model = rec.model;
            p.firmware = rec.firmware;
            p.templateName = rec.template;
            p.pbxId = pbxId;
            p.pbxPhoneId = rec.id;
            p.extNumber = rec.extNumber;
            p.extName = rec.extName;
            p.regStatus = rec.status;
            p.state = PhoneRow.ACTIVE;
            p.missedPolls = 0;
            p.lastSeen = now;
            p.removed = null;
            if (fresh) {
                store.insert(p);
                history.record("phone", p.uuid, EVENT_DISCOVERED, "Found on PBX #" + pbxId + (p.extNumber == null ? "" : " as extension " + p.extNumber) + ", " + p.regStatus, null);
                continue;
            }
            store.update(p);
            if (oldPbx != null && oldPbx != pbxId) {
                history.record("phone", p.uuid, EVENT_PBX, "Now listed by PBX #" + pbxId + " (was PBX #" + oldPbx + ")", null);
            } else if (wasGone) {
                history.record("phone", p.uuid, EVENT_DISCOVERED, "Back on PBX #" + pbxId, null);
            }
            if (!StringUtils.equals(oldStatus, p.regStatus) && oldStatus != null && p.regStatus != null) {
                history.record("phone", p.uuid, EVENT_STATUS, oldStatus + " -> " + p.regStatus + (p.extNumber == null ? "" : " (extension " + p.extNumber + ")"), null);
            }
        }
        for (PhoneRow p : store.ofPbx(pbxId)) {
            if (seen.contains(p.mac)) {
                continue;
            }
            if (PhoneRow.ACTIVE.equals(p.state)) {
                p.missedPolls++;
                if (p.missedPolls >= MISSING_AFTER_POLLS) {
                    p.state = PhoneRow.MISSING;
                    history.record("phone", p.uuid, EVENT_MISSING, "Not listed by PBX #" + pbxId + " for " + p.missedPolls + " polls", null);
                }
                store.update(p);
            } else if (PhoneRow.MISSING.equals(p.state) && p.lastSeen != null && p.lastSeen.isBefore(now.minus(REMOVED_AFTER))) {
                p.state = PhoneRow.REMOVED;
                p.removed = now;
                store.update(p);
                history.record("phone", p.uuid, EVENT_AUTO_REMOVED, "Missing for more than 7 days", null);
            }
        }
    }
}
