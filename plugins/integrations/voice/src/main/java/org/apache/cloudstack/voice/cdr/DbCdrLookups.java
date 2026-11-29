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
package org.apache.cloudstack.voice.cdr;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * {@link CdrAttributor.Lookups} over the assignment service and the numbers lane's tables, for one import or attribution pass. Trunks and DIDs are
 * read once and kept for the pass (hundreds of rows); owners are resolved through core's {@link AssignmentService}, so the dated, exact-beats-range
 * rules live in one place. A missing numbers table or an uninstalled numbers lane means "unknown", never an error: such calls stay unattributed
 * and are retried by the next pass.
 */
public class DbCdrLookups implements CdrAttributor.Lookups {
    private static final Logger LOG = LogManager.getLogger(DbCdrLookups.class);

    private final AssignmentService assignments;
    private final VoiceServices services;
    private final long providerId;
    private Map<String, Long> trunkIdBySip;
    private Map<String, List<String>> sipByCid;
    private Map<String, Long> didIdByNumber;
    private List<String[]> ranges;
    private boolean warnedNumbers;

    public DbCdrLookups(AssignmentService assignments, VoiceServices services, long providerId) {
        this.assignments = assignments;
        this.services = services;
        this.providerId = providerId;
    }

    private void load() {
        if (trunkIdBySip != null) {
            return;
        }
        trunkIdBySip = new HashMap<>();
        sipByCid = new HashMap<>();
        didIdByNumber = new HashMap<>();
        ranges = new ArrayList<>();
        if (VoiceDb.tableExists("voice_trunk")) {
            for (VoiceDb.Row r : VoiceDb.query("SELECT id, sip_user, cid_number FROM cloud.voice_trunk WHERE removed IS NULL AND provider_id = ?", providerId)) {
                String sip = r.str("sip_user");
                if (sip == null) {
                    continue;
                }
                trunkIdBySip.put(sip, r.lng("id", 0));
                String cid = digits(r.str("cid_number"));
                if (!cid.isEmpty()) {
                    sipByCid.computeIfAbsent(cid, k -> new ArrayList<>()).add(sip);
                }
            }
        }
        if (VoiceDb.tableExists("voice_did")) {
            for (VoiceDb.Row r : VoiceDb.query("SELECT id, number FROM cloud.voice_did WHERE removed IS NULL AND provider_id = ?", providerId)) {
                String n = r.str("number");
                if (n == null) {
                    continue;
                }
                if (n.endsWith("#")) {
                    ranges.add(new String[] {n.substring(0, n.length() - 1), String.valueOf(r.lng("id", 0))});
                } else {
                    didIdByNumber.put(n, r.lng("id", 0));
                }
            }
        }
    }

    static String digits(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }

    /** OTW writes a caller ID as 61… or 0…; the CDR Source is 61… . */
    private static String e164(String s) {
        String d = digits(s);
        return d.startsWith("0") && d.length() == 10 ? "61" + d.substring(1) : d;
    }

    private CdrAttributor.Owner owner(SubjectType t, String key, Instant at) {
        OwnerRef o = assignments.owner(t, providerId, key, at);
        return o == null ? null : new CdrAttributor.Owner(o.domainId, o.shared);
    }

    @Override
    public CdrAttributor.Owner trunkOwner(String sipUser, Instant at) {
        return owner(SubjectType.TRUNK, sipUser, at);
    }

    @Override
    public CdrAttributor.Owner didOwner(String number, Instant at) {
        return owner(SubjectType.DID, number, at);
    }

    @Override
    public Long trunkId(String sipUser) {
        load();
        return trunkIdBySip.get(sipUser);
    }

    @Override
    public List<String> sipUsersByCallerId(String cid) {
        load();
        List<String> l = sipByCid.get(e164(cid));
        return l == null ? new ArrayList<String>() : l;
    }

    @Override
    public Long didId(String number) {
        load();
        Long id = didIdByNumber.get(number);
        if (id != null) {
            return id;
        }
        String best = null;
        long bestId = 0;
        for (String[] r : ranges) {
            if (number != null && number.startsWith(r[0]) && (best == null || r[0].length() > best.length())) {
                best = r[0];
                bestId = Long.parseLong(r[1]);
            }
        }
        return best == null ? null : bestId;
    }

    @Override
    public Long ratingTrunk(String number, Instant at) {
        try {
            TrunkRef t = services.numbers().ratingTrunk(number, at);
            return t == null ? null : t.id;
        } catch (UnsupportedOperationException e) {
            if (!warnedNumbers) {
                warnedNumbers = true;
                LOG.warn("The numbers lane is not installed: calls to DIDs are attributed without a rating trunk");
            }
            return null;
        }
    }
}
