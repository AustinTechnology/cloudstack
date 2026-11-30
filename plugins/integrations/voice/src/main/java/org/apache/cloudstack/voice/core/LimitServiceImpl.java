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
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.db.GlobalLock;

/**
 * Per-domain limits (DESIGN 5.3): a plugin-owned equivalent of CloudStack resource limits that keeps the same semantics. The maximum is a
 * Domain-scoped ConfigKey (-1 unlimited, a domain value overrides the global default); usage is counted live over the domain and its children,
 * so there is no limits table and nothing to reconcile. Syncs never refuse: only creates and increases are checked, and admins are not exempt.
 *
 * <p>Convention used by the counts: a trunk's assignment key is {@code COALESCE(sip_user, carrier_id)}, a number's is its E.164 number or range
 * pattern, a PBX's is its uuid. Lane tables that do not exist yet count as zero.</p>
 */
public class LimitServiceImpl implements LimitService {
    private static final String DOMAIN_TREE = "a.domain_id IN (SELECT dm.id FROM cloud.domain dm WHERE dm.removed IS NULL AND dm.path LIKE CONCAT((SELECT pm.path FROM cloud.domain pm WHERE pm.id = ?), '%'))";
    private static final String OPEN = "a.voided IS NULL AND a.valid_from <= ? AND (a.valid_to IS NULL OR a.valid_to > ?)";

    @Inject
    private DomainDao domainDao;

    private static String countSql(LimitType type) {
        switch (type) {
            case TRUNKS:
                return "SELECT COUNT(*) AS n FROM cloud.voice_assignment a JOIN cloud.voice_trunk t ON a.subject_key = COALESCE(t.sip_user, t.carrier_id) "
                        + "WHERE a.subject_type = 'trunk' AND t.removed IS NULL AND t.state <> 'Removed' AND " + OPEN + " AND " + DOMAIN_TREE;
            case DIDS:
                return "SELECT COALESCE(SUM(COALESCE(d.range_size, 1)), 0) AS n FROM cloud.voice_assignment a JOIN cloud.voice_did d ON a.subject_key = d.number "
                        + "WHERE a.subject_type = 'did' AND d.removed IS NULL AND " + OPEN + " AND " + DOMAIN_TREE;
            case CHANNELS:
                return "SELECT COALESCE(SUM(t.channel_limit), 0) AS n FROM cloud.voice_assignment a JOIN cloud.voice_trunk t ON a.subject_key = COALESCE(t.sip_user, t.carrier_id) "
                        + "WHERE a.subject_type = 'trunk' AND t.type IN ('sip', 'teams_dr') AND t.removed IS NULL AND t.state <> 'Removed' AND " + OPEN + " AND " + DOMAIN_TREE;
            case PBXS:
                return "SELECT COUNT(*) AS n FROM cloud.voice_assignment a JOIN cloud.voice_pbx p ON a.subject_key = p.uuid "
                        + "WHERE a.subject_type = 'pbx' AND p.removed IS NULL AND " + OPEN + " AND " + DOMAIN_TREE;
            default:
                return "SELECT COUNT(*) AS n FROM cloud.voice_phone ph JOIN cloud.voice_pbx p ON p.id = ph.pbx_id AND p.removed IS NULL "
                        + "JOIN cloud.voice_assignment a ON a.subject_type = 'pbx' AND a.subject_key = p.uuid "
                        + "WHERE ph.removed IS NULL AND ph.state <> 'Removed' AND " + OPEN + " AND " + DOMAIN_TREE;
        }
    }

    /** The table a limit counts over, so a lane that has not landed yet counts as zero. */
    static String tableOf(LimitType type) {
        switch (type) {
            case TRUNKS:
            case CHANNELS:
                return "voice_trunk";
            case DIDS:
                return "voice_did";
            case PBXS:
                return "voice_pbx";
            default:
                return "voice_phone";
        }
    }

    protected long count(long domainId, LimitType type) {
        if (!VoiceDb.tableExists(tableOf(type))) {
            return 0;
        }
        Instant now = Instant.now();
        VoiceDb.Row r = VoiceDb.queryOne(countSql(type), now, now, domainId);
        return r == null ? 0 : r.lng("n", 0);
    }

    @Override
    public long max(long domainId, LimitType type) {
        Integer v;
        switch (type) {
            case TRUNKS:
                v = VoiceConfig.LimitTrunks.valueIn(domainId);
                break;
            case DIDS:
                v = VoiceConfig.LimitDids.valueIn(domainId);
                break;
            case CHANNELS:
                v = VoiceConfig.LimitChannels.valueIn(domainId);
                break;
            case PBXS:
                v = VoiceConfig.LimitPbxs.valueIn(domainId);
                break;
            default:
                v = VoiceConfig.LimitPhones.valueIn(domainId);
                break;
        }
        return v == null ? -1 : v;
    }

    @Override
    public Map<LimitType, Long> usage(long domainId) {
        Map<LimitType, Long> out = new EnumMap<>(LimitType.class);
        for (LimitType t : LimitType.values()) {
            out.put(t, count(domainId, t));
        }
        return out;
    }

    @Override
    public void check(long domainId, LimitType type, long delta) {
        long max = max(domainId, type);
        if (max < 0 || delta <= 0) {
            return;
        }
        long used = count(domainId, type);
        if (used + delta > max) {
            throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Voice limit reached: " + domainName(domainId) + " has " + used + " of " + max + " "
                    + type.noun() + " and this needs " + delta + " more. Raise " + type.key() + " in the domain's Settings tab (or the global default).");
        }
    }

    @Override
    public <T> T checkedCreate(long domainId, LimitType type, long delta, Supplier<T> create) {
        GlobalLock lock = GlobalLock.getInternLock("voice.limit." + domainId);
        try {
            if (!lock.lock(30)) {
                throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Another Voice create for this domain is in progress; try again shortly");
            }
            try {
                check(domainId, type, delta);
                return create.get();
            } finally {
                lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    private String domainName(long domainId) {
        DomainVO d = domainDao == null ? null : domainDao.findById(domainId);
        return d == null ? "domain " + domainId : "domain '" + d.getName() + "'";
    }
}
