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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;

/**
 * Voice as a HaloPSA billing meter (DESIGN 6.9): {@code voice.calls} is one amount per customer per period with a description ("412 calls, 31:07:45"),
 * and {@code voice.did.<type>} lines carry the DID prices. HaloPSA stays the only writer; this class only answers its questions.
 */
public class VoiceMeterSource implements BillingMeterSource {
    @Inject
    private CdrBilling billing;

    @Override
    public String key() {
        return "voice";
    }

    @Override
    public List<MeterDef> meters() {
        List<MeterDef> m = new ArrayList<>();
        m.add(new MeterDef(CdrBilling.CALLS_METER, "Voice call charges"));
        for (String t : BillingMath.DID_TYPES) {
            m.add(new MeterDef("voice.did." + t, "Phone numbers (" + t + ")"));
        }
        return m;
    }

    @Override
    public Readiness ready(BillingPeriod p, long domainId) {
        List<String> reasons = billing.notReadyReasons(p, domainId, liveAllowed());
        return reasons.isEmpty() ? Readiness.ok() : Readiness.blocked(reasons);
    }

    @Override
    public Snapshot read(BillingPeriod p) {
        CdrBilling.Snap snap = billing.snapshot(p);
        List<Row> rows = new ArrayList<>();
        for (CdrBilling.DomainBill b : snap.bills.values()) {
            for (Object[] r : CdrBilling.haloRows(b)) {
                rows.add(new Row(b.domainId, (String) r[0], (BigDecimal) r[1], (BigDecimal) r[2], (String) r[3]));
            }
        }
        return new Snapshot(snap.key, rows);
    }

    @Override
    public void applied(String snapshotKey, String runUuid, Set<Long> domainIds) {
        billing.applied(snapshotKey, runUuid, domainIds);
    }

    @Override
    public boolean liveAllowed() {
        return Boolean.TRUE.equals(CdrConfig.NetsipRetired.value());
    }
}
