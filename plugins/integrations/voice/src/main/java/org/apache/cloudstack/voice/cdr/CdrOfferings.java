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

import java.math.BigDecimal;
import java.time.Instant;

import javax.inject.Inject;

import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.spi.OfferingRef;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * What the CDR lane needs to know about offerings besides rating itself, always through the rating lane's interfaces or its documented tables: the
 * allowance of a trunk's plan (DESIGN 6.5), the offering that prices a DID (6.4), and the DID price. An uninstalled rating or numbers lane answers
 * "unknown".
 */
public class CdrOfferings {
    private static final Logger LOG = LogManager.getLogger(CdrOfferings.class);

    @Inject
    private VoiceServices services;

    private volatile boolean warned;

    /** Allowance seconds of the trunk's offering at {@code at}, or null when its plan has no allowance. */
    public Integer allowanceSeconds(long trunkId, Instant at) {
        Long offering = offeringId(trunkId, at);
        if (offering == null) {
            return null;
        }
        VoiceDb.Row r = VoiceDb.queryOne("SELECT plan_type, allowance_minutes FROM cloud.voice_offering WHERE id = ?", offering);
        if (r == null || !"allowance".equals(r.str("plan_type")) || r.get("allowance_minutes") == null) {
            return null;
        }
        return r.integer("allowance_minutes", 0) * 60;
    }

    public Long offeringId(long trunkId, Instant at) {
        try {
            OfferingRef o = services.offerings().offeringFor(trunkId, at);
            return o == null ? null : o.id;
        } catch (UnsupportedOperationException e) {
            notInstalled();
            return null;
        }
    }

    /** The offering that prices a DID: the one of its rating trunk at {@code at}, else the domain's {@code voice.offering.default}. */
    public Long didOfferingId(String number, long domainId, Instant at) {
        try {
            TrunkRef t = services.numbers().ratingTrunk(number, at);
            if (t != null) {
                Long o = offeringId(t.id, at);
                if (o != null) {
                    return o;
                }
            }
        } catch (UnsupportedOperationException e) {
            notInstalled();
        }
        return defaultOfferingId(domainId);
    }

    /** {@code voice.offering.default} (a Domain-scoped key owned by the rating lane): the domain's own value, else a parent's, else the global one. */
    public Long defaultOfferingId(long domainId) {
        Long d = domainId;
        String uuid = null;
        for (int depth = 0; d != null && depth < 12 && uuid == null; depth++) {
            VoiceDb.Row r = VoiceDb.queryOne("SELECT value FROM cloud.domain_details WHERE domain_id = ? AND name = 'voice.offering.default'", d);
            uuid = r == null ? null : r.str("value");
            if (uuid == null || uuid.isBlank()) {
                uuid = null;
                VoiceDb.Row p = VoiceDb.queryOne("SELECT parent FROM cloud.domain WHERE id = ?", d);
                d = p == null ? null : p.lng("parent");
            }
        }
        if (uuid == null) {
            VoiceDb.Row g = VoiceDb.queryOne("SELECT value FROM cloud.configuration WHERE name = 'voice.offering.default'");
            uuid = g == null ? null : g.str("value");
        }
        if (uuid == null || uuid.isBlank()) {
            return null;
        }
        VoiceDb.Row o = VoiceDb.queryOne("SELECT id FROM cloud.voice_offering WHERE uuid = ? AND removed IS NULL", uuid.trim());
        return o == null ? null : o.lng("id");
    }

    /** Monthly price ex GST, or null when the offering has none for the type (or the rating lane is not installed). */
    public BigDecimal didPrice(long offeringId, String didType) {
        try {
            return services.offerings().didPrice(offeringId, didType);
        } catch (UnsupportedOperationException e) {
            notInstalled();
            return null;
        }
    }

    private void notInstalled() {
        if (!warned) {
            warned = true;
            LOG.warn("The rating or numbers lane is not installed: allowances and DID prices are unknown");
        }
    }
}
