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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Readiness;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource.Snapshot;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.halopsa.spi.MeterDef;
import org.junit.Test;

public class UniFiOSMeterSourceTest {
    private static final BillingPeriod NOV = new BillingPeriod("halo:2026-11", Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"));
    private final Hist h = new Hist();
    private final MemStore store = new MemStore();
    private final AtomicBoolean live = new AtomicBoolean(false);
    private Instant now = Instant.parse("2026-12-02T00:00:00Z");
    private final UniFiOSMeterSource src = new UniFiOSMeterSource(h, store, live::get, () -> now);

    public UniFiOSMeterSourceTest() {
        h.controller(1, "alpha", 7, 1);
        h.ev(1, "CREATED", "2026-10-01T00:00:00Z");
    }

    @Test
    public void keyAndOnePricedMeterPerSize() {
        assertEquals("unifios", src.key());
        List<MeterDef> m = src.meters();
        assertEquals(3, m.size());
        assertEquals("unifios.controller.small", m.get(0).meterKey());
        assertEquals("UniFi OS Controller (hosted) \u2013 Small", m.get(0).label());
        assertEquals("unifios.controller.medium", m.get(1).meterKey());
        assertEquals("unifios.controller.large", m.get(2).meterKey());
        assertFalse("austin naming, never CloudStack", m.get(0).label().contains("CloudStack"));
        // a second offering of an existing size adds no meter
        h.offering(4, "Small 2027", "small", "25");
        assertEquals(3, src.meters().size());
    }

    @Test
    public void readyWhenOverAndConsistentBlockedOtherwise() {
        assertTrue(src.ready(NOV, 7).isReady());
        now = Instant.parse("2026-11-20T00:00:00Z");
        Readiness r = src.ready(NOV, 7);
        assertFalse(r.isReady());
        assertEquals("[period not ended]", r.reasons().toString());
        now = Instant.parse("2026-12-02T00:00:00Z");
        h.controller(2, "orphan", 7, 1);
        assertEquals("[controller orphan has no create event]", src.ready(NOV, 7).reasons().toString());
        assertTrue("another domain is not blocked by it", src.ready(NOV, 8).isReady());
    }

    @Test
    public void readIsRecordedAndStable() {
        Snapshot a = src.read(NOV);
        assertEquals(1, a.rows().size());
        assertEquals("1.0000", a.rows().get(0).quantity().toPlainString());
        Snapshot b = src.read(NOV);
        assertEquals(a.snapshotKey(), b.snapshotKey());
        assertEquals(1, store.rows.size());
        assertEquals(NOV.from(), store.find(a.snapshotKey()).from);
        h.ev(1, "DELETED", "2026-11-11T00:00:00Z");
        Snapshot c = src.read(NOV);
        assertFalse(a.snapshotKey().equals(c.snapshotKey()));
        assertEquals("0.3333", c.rows().get(0).quantity().toPlainString());
    }

    @Test
    public void appliedIsIdempotentAndRefusesASupersededSnapshot() {
        String key = src.read(NOV).snapshotKey();
        src.applied(key, "run-1", new HashSet<>(Arrays.asList(7L)));
        assertEquals(1, store.applies);
        // the same call again, and another run for the same key, change nothing
        src.applied(key, "run-1", new HashSet<>(Arrays.asList(7L)));
        src.applied(key, "run-2", new HashSet<>(Arrays.asList(7L)));
        assertEquals(1, store.applies);
        assertEquals("run-1", store.find(key).appliedRunUuid);
        // another domain of the same snapshot is added
        src.applied(key, "run-2", new HashSet<>(Arrays.asList(7L, 9L)));
        assertEquals(2, store.applies);
        assertEquals(new HashSet<>(Arrays.asList(7L, 9L)), store.find(key).domainIds);
        // a frozen snapshot stays accepted even when history later moves on
        h.ev(1, "STATUS_CHANGED", "2026-11-05T00:00:00Z");
        src.applied(key, "run-3", new HashSet<>(Arrays.asList(7L)));
    }

    @Test
    public void appliedThrowsWhenTheKeyIsNoLongerCurrentOrUnknown() {
        String key = src.read(NOV).snapshotKey();
        h.ev(1, "DELETED", "2026-11-11T00:00:00Z");
        try {
            src.applied(key, "run-1", new HashSet<>(Arrays.asList(7L)));
            fail("superseded");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("superseded"));
        }
        assertEquals(0, store.applies);
        try {
            src.applied("nope", "run-1", new HashSet<>(Arrays.asList(7L)));
            fail("unknown");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("unknown"));
        }
    }

    @Test
    public void liveFollowsTheConfigGuard() {
        assertFalse(src.liveAllowed());
        live.set(true);
        assertTrue(src.liveAllowed());
    }

    @Test
    public void everyEventPageIsRead() {
        for (int i = 0; i < 12000; i++) {
            h.ev(1, "STATUS_CHANGED", "2026-11-05T00:00:00Z");
        }
        // the key reflects the highest event id, so the last page was read
        String k = src.usage(NOV).snapshotKey;
        h.ev(1, "STATUS_CHANGED", "2026-11-06T00:00:00Z");
        assertFalse(k.equals(src.usage(NOV).snapshotKey));
    }
}
