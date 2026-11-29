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
package org.apache.cloudstack.halopsa.billing.engine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;

/** A scripted source standing in for Voice: rows, per-domain readiness, and a record of every call HaloPSA makes. */
public class FakeMeterSource implements BillingMeterSource {
    public final List<Row> rows = new ArrayList<>();
    public final Map<Long, List<String>> notReady = new HashMap<>();
    public final List<String> calls = new ArrayList<>();
    public final List<Set<Long>> appliedDomains = new ArrayList<>();
    public boolean live = true;
    public RuntimeException applyFails;

    public FakeMeterSource row(long domain, String meter, String qty, String price, String desc) {
        rows.add(new Row(domain, meter, new BigDecimal(qty), new BigDecimal(price), desc));
        return this;
    }

    @Override
    public String key() {
        return "voice";
    }

    @Override
    public List<MeterDef> meters() {
        return Arrays.asList(new MeterDef("voice.calls", "Call charges"), new MeterDef("voice.did.fnn", "Phone numbers (fnn)"));
    }

    @Override
    public Readiness ready(BillingPeriod p, long domainId) {
        calls.add("ready:" + p.key() + ":" + domainId);
        List<String> why = notReady.get(domainId);
        return why == null ? Readiness.ok() : Readiness.blocked(why);
    }

    @Override
    public Snapshot read(BillingPeriod p) {
        calls.add("read:" + p.key());
        return new Snapshot("snap-" + p.key(), rows);
    }

    @Override
    public void applied(String snapshotKey, String runUuid, Set<Long> domainIds) {
        calls.add("applied:" + snapshotKey + ":" + runUuid);
        if (applyFails != null) {
            throw applyFails;
        }
        appliedDomains.add(domainIds);
    }

    @Override
    public boolean liveAllowed() {
        return live;
    }
}
