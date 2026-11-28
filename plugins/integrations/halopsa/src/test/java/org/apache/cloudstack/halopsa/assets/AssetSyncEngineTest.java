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
package org.apache.cloudstack.halopsa.assets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.halopsa.assets.AssetTestSupport.FakeHalo;
import org.apache.cloudstack.halopsa.assets.AssetTestSupport.MemStore;
import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem.Action;
import org.apache.cloudstack.halopsa.assets.sync.AssetSyncEngine;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** The engine end to end with a Halo stand-in and a writer that behaves like the outbox: dry-run records only, live reads, writes, reads back. */
public class AssetSyncEngineTest {
    private static final String VM1 = "11111111-1111-1111-1111-111111111111";
    private static final String VM2 = "22222222-2222-2222-2222-222222222222";
    private static final String PBX = "33333333-3333-3333-3333-333333333333";

    /** Mirrors OutboxWriter's contract without a database. */
    static class FakeWriter implements HaloWriter {
        final List<HaloWriteIntent> intents = new ArrayList<>();
        final List<String> summaries = new ArrayList<>();
        final FakeHalo halo;
        Mode mode = Mode.DRYRUN;

        FakeWriter(FakeHalo halo) {
            this.halo = halo;
        }

        @Override
        public HaloWriteResult submit(HaloWriteIntent in) {
            intents.add(in);
            Reconciler.Before b = in.getReconciler().before(halo);
            summaries.add(b.getSummary());
            if (mode == Mode.DRYRUN) {
                return new HaloWriteResult(intents.size(), "u" + intents.size(), OutboxState.dry_run, b.getExistingId(), b.getSummary());
            }
            if (b.getAction() == Reconciler.Before.Action.NO_CHANGE) {
                return new HaloWriteResult(intents.size(), "u", OutboxState.no_change, b.getExistingId(), b.getSummary());
            }
            try {
                ObjectNode sent = (ObjectNode) AssetTestSupport.MAPPER.readTree(in.getPayloadJson()).get(0);
                long id = sent.has("id") ? sent.get("id").asLong() : b.getExistingId() != null ? b.getExistingId() : 900 + intents.size();
                ObjectNode[] holder = {null};
                for (JsonNode x : halo.assets) {
                    if (x.path("id").asLong() == id) {
                        holder[0] = (ObjectNode) x;
                    }
                }
                if (holder[0] == null) {
                    holder[0] = AssetTestSupport.haloAsset(id, "", 0, null, false);
                    halo.assets.add(holder[0]);
                }
                sent.fields().forEachRemaining(e -> {
                    if (!"fields".equals(e.getKey())) {
                        holder[0].set(e.getKey(), e.getValue());
                    }
                });
                Reconciler.After after = in.getReconciler().after(halo, AssetTestSupport.MAPPER.createObjectNode().put("id", id));
                return new HaloWriteResult(intents.size(), "u", after.isOk() ? OutboxState.verified : OutboxState.rejected, after.getObjectId(), after.getDetail());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private FakeHalo halo;
    private FakeWriter writer;
    private MemStore store;
    private List<VmSnapshot> vms;
    private AssetTypeMap typeMap;
    private HistoryService history;
    private HaloAlerts alerts;
    private CustomerMappingService mappings;
    private Mode featureMode;
    private AssetSyncEngine engine;

    @Before
    public void setUp() {
        halo = new FakeHalo();
        halo.sites.add(site(31, 716, true));
        halo.sites.add(site(18, 716, false));
        halo.sites.add(site(25, 716, false));
        writer = new FakeWriter(halo);
        store = new MemStore();
        vms = new ArrayList<>();
        vms.add(AssetTestSupport.vm(VM1, "web1"));
        vms.add(AssetTestSupport.vm(VM2, "db1"));
        VmSnapshot pbx = AssetTestSupport.vm(PBX, "ACME-NP2-PBX1");
        pbx.domainId = 1;
        vms.add(pbx);
        typeMap = AssetTestSupport.typeMap(true);
        history = mock(HistoryService.class);
        alerts = mock(HaloAlerts.class);
        mappings = mock(CustomerMappingService.class);
        when(mappings.resolve(any(), any())).thenAnswer(inv -> {
            org.apache.cloudstack.halopsa.spi.ResourceRef r = inv.getArgument(0);
            if (PBX.equals(r.getUuid())) {
                return AssetTestSupport.mapped(12, ServiceClass.INTERNAL, null);
            }
            return AssetTestSupport.mapped(716, ServiceClass.CUSTOMER, null);
        });
        featureMode = Mode.DRYRUN;
        engine = new AssetSyncEngine(halo, writer, f -> featureMode, mappings, history, alerts, mock(HaloMetrics.class), store, () -> vms, () -> typeMap);
    }

    private static ObjectNode site(long id, long client, boolean inactive) {
        ObjectNode s = AssetTestSupport.MAPPER.createObjectNode();
        s.put("id", id);
        s.put("client_id", client);
        s.put("inactive", inactive);
        return s;
    }

    @Test
    public void dryRunPlansEveryCreateAndRecordsButWritesNothing() {
        List<PlanItem> items = engine.plan(null, false);
        assertEquals(3, items.size());
        engine.apply(items, 7L);
        // two creates, the internal PBX is skipped
        assertEquals(2, writer.intents.size());
        for (HaloWriteIntent i : writer.intents) {
            assertEquals("POST", i.getMethod());
            assertEquals("Asset", i.getPath());
            assertEquals("ASSET_CREATE", i.getOperation());
            assertTrue(i.getNaturalKey(), i.getNaturalKey().matches("asset:[0-9a-f-]{36}:716"));
            assertEquals(Long.valueOf(7), i.getUserId());
        }
        assertTrue(writer.summaries.get(0), writer.summaries.get(0).startsWith("would create asset (type 777, client 716, site 18)"));
        assertTrue("dry-run never changes Halo", halo.assets.isEmpty());
        // the lowest active site of the client is used: 18 (31 is inactive)
        assertTrue(items.get(0).payload.contains("\"site_id\":18"));
        for (AssetLink l : store.all()) {
            assertEquals(AssetLink.PENDING, l.state);
            assertNull("no Halo id in dry-run", l.haloAssetId);
        }
        verify(history, never()).record(any(org.apache.cloudstack.halopsa.spi.ResourceRef.class), any(), anyString(), anyString(), any(), any());
    }

    @Test
    public void liveCreateThenNoChangeThenUpdateThenInactivate() {
        featureMode = Mode.LIVE;
        writer.mode = Mode.LIVE;
        vms.remove(2);
        engine.apply(engine.plan(null, false), null);
        assertEquals(2, halo.assets.size());
        for (AssetLink l : store.all()) {
            assertEquals(AssetLink.ACTIVE, l.state);
            assertTrue(l.haloAssetId > 0);
            assertTrue(l.lastHash != null && !l.lastHash.isEmpty());
        }
        verify(history, org.mockito.Mockito.times(2)).record(any(org.apache.cloudstack.halopsa.spi.ResourceRef.class), any(), eq("Asset"), anyString(), any(), any());

        // second pass: nothing to write
        int before = writer.intents.size();
        List<PlanItem> again = engine.plan(null, false);
        for (PlanItem p : again) {
            assertEquals(p.toString(), Action.NO_CHANGE, p.action);
        }
        engine.apply(again, null);
        assertEquals(before, writer.intents.size());

        // a CloudStack change becomes one update of the same Halo asset
        vms.get(0).vcpu = 16;
        List<PlanItem> upd = engine.plan(null, false);
        PlanItem u = null;
        for (PlanItem p : upd) {
            if (p.action == Action.UPDATE) {
                assertNull(u);
                u = p;
            }
        }
        assertEquals(VM1, u.resourceUuid);
        assertTrue(u.reason, u.reason.contains("CloudStack attributes changed"));
        engine.apply(upd, null);
        assertEquals("ASSET_UPDATE", writer.intents.get(writer.intents.size() - 1).getOperation());
        assertTrue(writer.intents.get(writer.intents.size() - 1).getPayloadJson().contains("\"id\":" + u.haloAssetId));
        for (PlanItem p : engine.plan(null, false)) {
            assertEquals(Action.NO_CHANGE, p.action);
        }

        // destroying the VM inactivates the asset, never deletes it
        vms.get(0).state = "Destroyed";
        List<PlanItem> dead = engine.plan(null, false);
        engine.apply(dead, null);
        for (HaloWriteIntent i : writer.intents) {
            assertFalse(i.getMethod(), "DELETE".equals(i.getMethod()));
        }
        assertEquals(2, halo.assets.size());
        for (AssetLink l : store.forResource(VmSnapshot.TYPE, VM1)) {
            assertEquals(AssetLink.INACTIVE, l.state);
        }
        boolean inactive = false;
        for (JsonNode a : halo.assets) {
            if (a.path("inventory_number").asText().equals(VM1)) {
                inactive = a.path("inactive").asBoolean();
            }
        }
        assertTrue(inactive);
        // an expunged VM whose link is already inactive plans nothing more
        vms.remove(0);
        for (PlanItem p : engine.plan(null, false)) {
            assertFalse(p.toString(), p.resourceUuid.equals(VM1) && p.action == Action.INACTIVATE);
        }
    }

    @Test(expected = IllegalStateException.class)
    public void applyIsRefusedWhenTheModeIsOff() {
        featureMode = Mode.OFF;
        engine.apply(engine.plan(null, false), null);
    }

    @Test
    public void incompleteHaloScanWritesNothing() {
        featureMode = Mode.LIVE;
        writer.mode = Mode.LIVE;
        halo.incomplete = true;
        List<PlanItem> items = engine.plan(null, false);
        for (PlanItem p : items) {
            assertTrue(p.toString(), p.action == Action.DEFERRED || p.action == Action.SKIP_INTERNAL);
        }
        engine.apply(items, null);
        assertTrue(writer.intents.isEmpty());
    }

    @Test
    public void dirtyFlagIsClearedWhenHandledAndKeptWhenDeferred() {
        featureMode = Mode.DRYRUN;
        store.dirty.add(VM1);
        engine.syncSome(Collections.singleton(VM1));
        assertTrue("handled: flag cleared", store.dirty.isEmpty());
        halo.incomplete = true;
        store.dirty.add(VM2);
        engine.syncSome(Collections.singleton(VM2));
        assertEquals("deferred: flag kept", Collections.singletonList(VM2), store.dirty);
    }

    @Test
    public void missingAssetIsOrphanedAlertsAndIsRecreatedOnlyWhenAnAdminAsksForThatVm() {
        featureMode = Mode.LIVE;
        writer.mode = Mode.LIVE;
        AssetLink l = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.ACTIVE, "h");
        store.links.add(l);
        vms.remove(2);
        vms.remove(1);
        engine.apply(engine.plan(null, false), null);
        assertEquals(AssetLink.ORPHANED, l.state);
        assertTrue(writer.intents.isEmpty());
        verify(alerts).raiseOnTransition(eq("asset." + VM1), eq(HaloAlerts.State.FAULT), anyString(), anyString());

        List<PlanItem> retry = engine.plan(Collections.singleton(VM1), true);
        assertEquals(Action.CREATE, retry.get(0).action);
        engine.apply(retry, null);
        assertEquals(AssetLink.ACTIVE, l.state);
        assertEquals(1, halo.assets.size());
    }

    @Test
    public void withoutAProviderEveryWriteIsBlockedAndNothingIsRead() {
        halo.configured = false;
        List<PlanItem> items = engine.plan(null, false);
        for (PlanItem p : items) {
            if (p.action.writes()) {
                assertEquals("no enabled HaloPSA provider", p.blocked);
            }
        }
        assertTrue(halo.calls.toString(), halo.calls.isEmpty());
        engine.apply(items, null);
        assertTrue(writer.intents.isEmpty());
    }

    @Test
    public void duplicateInventoryNumbersInHaloBlockTheWrite() {
        featureMode = Mode.LIVE;
        writer.mode = Mode.LIVE;
        halo.assets.add(AssetTestSupport.haloAsset(1, VM1, 716, 18L, false));
        halo.assets.add(AssetTestSupport.haloAsset(2, VM1, 716, 18L, false));
        vms.remove(2);
        vms.remove(1);
        List<PlanItem> items = engine.plan(null, false);
        assertEquals(Action.CONFLICT, items.get(0).action);
        engine.apply(items, null);
        assertTrue(writer.intents.isEmpty());
    }
}
