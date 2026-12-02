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
package org.apache.cloudstack.unifios.billing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;
import org.apache.cloudstack.unifios.billing.UsageCalculator.Usage;
import org.apache.cloudstack.unifios.core.ControllerHistory;
import org.apache.cloudstack.unifios.core.ControllerHistory.EventRow;
import org.apache.cloudstack.unifios.core.OfferingRow;
import org.apache.cloudstack.unifios.core.UniFiOSConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.Gson;

/**
 * UniFi OS Controllers as a HaloPSA billing meter (DESIGN 8): one PRICED meter per size, {@code unifios.controller.<meter_key>}, quantity in
 * controller-months, unit price from the size offering. HaloPSA stays the only writer; this class answers its questions and reads the history only
 * through {@link ControllerHistory}.
 */
public class UniFiOSMeterSource implements BillingMeterSource {
    private static final Logger LOG = LogManager.getLogger(UniFiOSMeterSource.class);
    public static final String KEY = "unifios";
    private static final int PAGE = 5000;

    @Inject
    private ControllerHistory history;
    @Inject
    private SnapshotStore store;
    private BooleanSupplier live = () -> Boolean.TRUE.equals(UniFiOSConfig.BillingLive.value());
    private Supplier<Instant> clock = Instant::now;

    public UniFiOSMeterSource() {
    }

    public UniFiOSMeterSource(ControllerHistory history, SnapshotStore store, BooleanSupplier live, Supplier<Instant> clock) {
        this.history = history;
        this.store = store;
        this.live = live;
        this.clock = clock;
    }

    @Override
    public String key() {
        return KEY;
    }

    @Override
    public List<MeterDef> meters() {
        Map<String, String> byKey = new LinkedHashMap<>();
        for (OfferingRow o : history.offerings()) {
            byKey.putIfAbsent(o.meterKey, "UniFi OS Controller (hosted) \u2013 " + o.name);
        }
        List<MeterDef> out = new ArrayList<>();
        for (Map.Entry<String, String> e : byKey.entrySet()) {
            out.add(new MeterDef(UsageCalculator.meterOf(e.getKey()), e.getValue()));
        }
        return out;
    }

    @Override
    public Readiness ready(BillingPeriod p, long domainId) {
        List<String> reasons = new ArrayList<>(reasons(p, usage(p), domainId));
        return reasons.isEmpty() ? Readiness.ok() : Readiness.blocked(reasons);
    }

    /** Why the period cannot be billed for a domain: the period not being over, or inconsistent history. */
    public List<String> reasons(BillingPeriod p, Usage u, long domainId) {
        List<String> out = new ArrayList<>();
        if (clock.get().isBefore(p.to())) {
            out.add("period not ended");
        }
        List<String> d = u.problems.get(domainId);
        if (d != null) {
            out.addAll(d);
        }
        return out;
    }

    @Override
    public Snapshot read(BillingPeriod p) {
        Usage u = usage(p);
        store.saveIfAbsent(u.snapshotKey, p.key(), p.from(), p.to(), rowsJson(u));
        return new Snapshot(u.snapshotKey, u.rows);
    }

    /** The calculation without recording it: what {@code listUniFiOSBillingUsage} shows. */
    public Usage usage(BillingPeriod p) {
        List<EventRow> events = new ArrayList<>();
        long after = 0;
        while (true) {
            List<EventRow> page = history.eventsAfter(after, PAGE);
            events.addAll(page);
            if (page.size() < PAGE) {
                break;
            }
            after = page.get(page.size() - 1).id;
        }
        return UsageCalculator.compute(p, history.controllers(), history.offerings(), events);
    }

    @Override
    public void applied(String snapshotKey, String runUuid, Set<Long> domainIds) {
        SnapshotStore.Stored s = store.find(snapshotKey);
        if (s == null) {
            throw new IllegalStateException("unknown UniFi OS billing snapshot " + snapshotKey);
        }
        if (s.appliedAt != null) {
            Set<Long> merged = new HashSet<>(s.domainIds);
            boolean grows = merged.addAll(domainIds);
            if (!runUuid.equals(s.appliedRunUuid)) {
                LOG.info("UniFi OS billing snapshot {} already applied by run {}; run {} accepted", snapshotKey, s.appliedRunUuid, runUuid);
            }
            if (grows) {
                store.markApplied(snapshotKey, runUuid, merged);
            }
            return;
        }
        String now = usage(new BillingPeriod(s.periodKey, s.from, s.to)).snapshotKey;
        if (!now.equals(snapshotKey)) {
            throw new IllegalStateException("UniFi OS billing snapshot " + snapshotKey + " is superseded by " + now + "; run a new preview");
        }
        store.markApplied(snapshotKey, runUuid, domainIds);
    }

    @Override
    public boolean liveAllowed() {
        return live.getAsBoolean();
    }

    private static String rowsJson(Usage u) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Row r : u.rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("domainId", r.domainId());
            m.put("meter", r.meterKey());
            m.put("quantity", r.quantity().toPlainString());
            m.put("unitPriceEx", r.unitPriceEx().toPlainString());
            m.put("description", r.description());
            rows.add(m);
        }
        return new Gson().toJson(rows);
    }
}
