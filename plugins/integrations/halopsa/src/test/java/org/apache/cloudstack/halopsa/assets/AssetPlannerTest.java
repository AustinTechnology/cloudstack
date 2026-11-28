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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.apache.cloudstack.halopsa.assets.AssetTestSupport.FakeHalo;
import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.AssetAttributes;
import org.apache.cloudstack.halopsa.assets.plan.AssetPayloadBuilder;
import org.apache.cloudstack.halopsa.assets.plan.AssetPlanner;
import org.apache.cloudstack.halopsa.assets.plan.HaloAssetIndex;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem.Action;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** The assets planner against shapes taken from the P0 fixtures: every branch of DESIGN 6.2/6.3 and P8. */
public class AssetPlannerTest {
    private static final Instant NOW = Instant.parse("2026-11-29T05:00:00Z");
    private static final String VM1 = "11111111-1111-1111-1111-111111111111";
    private static final String VM2 = "22222222-2222-2222-2222-222222222222";

    private static HaloAssetIndex index(boolean complete, JsonNode... rows) {
        return HaloAssetIndex.of(Arrays.asList(rows), complete, AssetTestSupport.TYPE_ID);
    }

    private static List<PlanItem> plan(List<VmSnapshot> vms, AssetPlanner.Resolver r, AssetTypeMap tm, HaloAssetIndex idx, List<AssetLink> links) {
        return AssetPlanner.plan(vms, true, r, c -> 42L, tm, idx, links, NOW);
    }

    private static AssetPlanner.Resolver customer(long client) {
        return vm -> AssetTestSupport.mapped(client, ServiceClass.CUSTOMER, null);
    }

    private static PlanItem only(List<PlanItem> items, Action a) {
        PlanItem found = null;
        for (PlanItem p : items) {
            if (p.action == a) {
                assertNull("two " + a, found);
                found = p;
            }
        }
        assertNotNull("no " + a + " in " + items, found);
        return found;
    }

    private static String hashFor(VmSnapshot vm, long client, Long site, AssetTypeMap tm) {
        return AssetPayloadBuilder.active(vm, "customer", client, site, tm, null, NOW).hash;
    }

    @Test
    public void unmappedVmGetsNoAsset() {
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "rootvm")), vm -> Optional.empty(), AssetTestSupport.typeMap(true), index(true), new ArrayList<>());
        assertEquals(1, items.size());
        assertEquals(Action.SKIP_UNMAPPED, items.get(0).action);
        assertNull(items.get(0).payload);
    }

    @Test
    public void internalVmGetsNoAssetAndItsOldAssetIsInactivated() {
        VmSnapshot vm = AssetTestSupport.vm(VM1, "ACME-NP2-PBX1");
        AssetLink old = AssetTestSupport.link(1, VM1, 12, 500L, AssetLink.ACTIVE, "h");
        List<PlanItem> items = plan(Collections.singletonList(vm), v -> AssetTestSupport.mapped(12, ServiceClass.INTERNAL, null), AssetTestSupport.typeMap(true), index(true), Arrays.asList(old));
        assertEquals(Action.SKIP_INTERNAL, only(items, Action.SKIP_INTERNAL).action);
        PlanItem ina = only(items, Action.INACTIVATE);
        assertEquals(Long.valueOf(500), ina.haloAssetId);
        assertTrue(ina.payload, ina.payload.contains("\"inactive\":true") && ina.payload.contains("\"status_id\":5") && ina.payload.contains("\"id\":500"));
        assertTrue("never a delete", !ina.payload.toLowerCase().contains("delete"));
    }

    @Test
    public void newCustomerVmIsCreatedUnderTheMappedClientAndMainSite() {
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(716), AssetTestSupport.typeMap(true), index(true), new ArrayList<>());
        PlanItem p = only(items, Action.CREATE);
        assertNull(p.blocked);
        assertEquals(Long.valueOf(716), p.clientId);
        assertEquals(Long.valueOf(42), p.siteId);
        JsonNode body;
        try {
            body = AssetTestSupport.MAPPER.readTree(p.payload).get(0);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        assertEquals(AssetTestSupport.TYPE_ID, body.get("assettype_id").asLong());
        assertEquals(716, body.get("client_id").asLong());
        assertEquals(42, body.get("site_id").asLong());
        assertEquals(VM1, body.get("inventory_number").asText());
        assertEquals(VM1, body.get("key_field").asText());
        assertEquals(false, body.get("inactive").asBoolean());
        assertTrue("no id on a create", !body.has("id"));
        JsonNode fields = body.get("fields");
        boolean key = false;
        boolean vcpu = false;
        for (JsonNode f : fields) {
            key |= f.get("id").asLong() == AssetTestSupport.KEY_FIELD && VM1.equals(f.get("value").asText());
            vcpu |= f.get("id").asLong() == 11 && "4".equals(f.get("value").asText());
        }
        assertTrue("key field carries the VM uuid", key);
        assertTrue("vcpu field", vcpu);
    }

    @Test
    public void mappingSiteWinsOverTheMainSite() {
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), vm -> AssetTestSupport.mapped(716, ServiceClass.CUSTOMER, 99L), AssetTestSupport.typeMap(true),
                index(true), new ArrayList<>());
        assertEquals(Long.valueOf(99), only(items, Action.CREATE).siteId);
    }

    @Test
    public void createIsBlockedUntilTheAssetTypeIsConfigured() {
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(716), AssetTestSupport.typeMap(false), HaloAssetIndex.notScanned(), new ArrayList<>());
        PlanItem p = only(items, Action.CREATE);
        assertNotNull(p.blocked);
        assertTrue(p.blocked.contains("not configured"));
    }

    @Test
    public void existingAssetWithTheSameInventoryNumberIsAdoptedNotDuplicated() {
        JsonNode existing = AssetTestSupport.haloAsset(900, VM1, 716, 42L, false);
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(716), AssetTestSupport.typeMap(true), index(true, existing), new ArrayList<>());
        PlanItem p = only(items, Action.UPDATE);
        assertEquals(Long.valueOf(900), p.haloAssetId);
        assertTrue(p.reason, p.reason.contains("adopts existing Halo asset 900"));
        assertTrue(p.payload.contains("\"id\":900"));
    }

    @Test
    public void twoAssetsWithOneInventoryNumberIsAConflict() {
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(716), AssetTestSupport.typeMap(true),
                index(true, AssetTestSupport.haloAsset(900, VM1, 716, 42L, false), AssetTestSupport.haloAsset(901, VM1, 716, 42L, false)), new ArrayList<>());
        assertEquals(Action.CONFLICT, items.get(0).action);
    }

    @Test
    public void incompleteScanNeverCreatesOrOrphans() {
        VmSnapshot vm = AssetTestSupport.vm(VM1, "web1");
        List<PlanItem> none = plan(Collections.singletonList(vm), customer(716), AssetTestSupport.typeMap(true), index(false), new ArrayList<>());
        assertEquals(Action.DEFERRED, none.get(0).action);
        AssetLink l = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.ACTIVE, "h");
        List<PlanItem> known = plan(Collections.singletonList(vm), customer(716), AssetTestSupport.typeMap(true), index(false), Arrays.asList(l));
        assertEquals(Action.DEFERRED, known.get(0).action);
    }

    @Test
    public void assetMissingFromACompleteScanIsOrphanedAndNotRecreated() {
        AssetLink l = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.ACTIVE, "h");
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(716), AssetTestSupport.typeMap(true), index(true), Arrays.asList(l));
        assertEquals(1, items.size());
        assertEquals(Action.ORPHANED, items.get(0).action);
        assertTrue(!items.get(0).action.writes());
    }

    @Test
    public void inSyncAssetIsNoChangeAndDriftIsUpdated() {
        AssetTypeMap tm = AssetTestSupport.typeMap(true);
        VmSnapshot vm = AssetTestSupport.vm(VM1, "web1");
        String h = hashFor(vm, 716, 42L, tm);
        AssetLink l = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.ACTIVE, h);
        assertEquals(Action.NO_CHANGE, plan(Collections.singletonList(vm), customer(716), tm, index(true, AssetTestSupport.haloAsset(900, VM1, 716, 42L, false)), Arrays.asList(l)).get(0).action);

        PlanItem inactive = plan(Collections.singletonList(vm), customer(716), tm, index(true, AssetTestSupport.haloAsset(900, VM1, 716, 42L, true)), Arrays.asList(l)).get(0);
        assertEquals(Action.UPDATE, inactive.action);
        assertTrue(inactive.reason, inactive.reason.contains("inactive in Halo"));

        PlanItem site = plan(Collections.singletonList(vm), customer(716), tm, index(true, AssetTestSupport.haloAsset(900, VM1, 716, 7L, false)), Arrays.asList(l)).get(0);
        assertEquals(Action.UPDATE, site.action);
        assertTrue(site.reason, site.reason.contains("Halo site is 7, should be 42"));

        PlanItem client = plan(Collections.singletonList(vm), customer(716), tm, index(true, AssetTestSupport.haloAsset(900, VM1, 555, 42L, false)), Arrays.asList(l)).get(0);
        assertEquals(Action.UPDATE, client.action);
        assertTrue(client.reason, client.reason.contains("Halo client is 555, should be 716"));

        vm.vcpu = 8;
        PlanItem changed = plan(Collections.singletonList(vm), customer(716), tm, index(true, AssetTestSupport.haloAsset(900, VM1, 716, 42L, false)), Arrays.asList(l)).get(0);
        assertEquals(Action.UPDATE, changed.action);
        assertTrue(changed.reason, changed.reason.contains("CloudStack attributes changed"));
    }

    @Test
    public void lastSyncedNeverChangesTheHashButAnAttributeDoes() {
        AssetTypeMap tm = AssetTestSupport.typeMap(true);
        VmSnapshot vm = AssetTestSupport.vm(VM1, "web1");
        String a = AssetPayloadBuilder.active(vm, "customer", 716, 42L, tm, null, NOW).hash;
        String b = AssetPayloadBuilder.active(vm, "customer", 716, 42L, tm, null, NOW.plusSeconds(3600)).hash;
        assertEquals(a, b);
        vm.ramMb = 16384;
        assertNotEquals(a, AssetPayloadBuilder.active(vm, "customer", 716, 42L, tm, null, NOW).hash);
    }

    @Test
    public void destroyedVmInactivatesItsAssetAndAGoneVmToo() {
        VmSnapshot vm = AssetTestSupport.vm(VM1, "web1");
        vm.state = "Destroyed";
        AssetLink l = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.ACTIVE, "h");
        List<PlanItem> items = plan(Collections.singletonList(vm), customer(716), AssetTestSupport.typeMap(true), index(true), Arrays.asList(l));
        assertEquals(Action.INACTIVATE, items.get(0).action);
        assertTrue(items.get(0).reason.contains("Destroyed"));
        // already inactive: nothing to do
        AssetLink done = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.INACTIVE, "h");
        assertEquals(Action.NO_CHANGE, plan(Collections.singletonList(vm), customer(716), AssetTestSupport.typeMap(true), index(true), Arrays.asList(done)).get(0).action);
        // expunged: the VM is no longer listed at all
        List<PlanItem> gone = plan(new ArrayList<>(), customer(716), AssetTestSupport.typeMap(true), index(true), Arrays.asList(l));
        assertEquals(Action.INACTIVATE, gone.get(0).action);
        assertTrue(gone.get(0).reason.contains("no longer exists"));
    }

    @Test
    public void clientChangeInactivatesTheOldAssetAndCreatesUnderTheNewClient() {
        AssetLink old = AssetTestSupport.link(1, VM1, 100, 500L, AssetLink.ACTIVE, "h");
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(200), AssetTestSupport.typeMap(true), index(true, AssetTestSupport.haloAsset(500, VM1, 100, 42L, false)),
                Arrays.asList(old));
        PlanItem ina = only(items, Action.INACTIVATE);
        assertEquals(Long.valueOf(100), ina.clientId);
        assertEquals(Long.valueOf(500), ina.haloAssetId);
        PlanItem create = only(items, Action.CREATE);
        assertEquals(Long.valueOf(200), create.clientId);
        assertNull("the new asset is not the old one", create.haloAssetId);
    }

    @Test
    public void conflictAndOrphanedLinksAreLeftAloneUntilAnAdminRetries() {
        AssetLink l = AssetTestSupport.link(1, VM1, 716, 900L, AssetLink.ORPHANED, "h");
        l.lastError = "gone";
        List<PlanItem> items = plan(Collections.singletonList(AssetTestSupport.vm(VM1, "web1")), customer(716), AssetTestSupport.typeMap(true), index(true), Arrays.asList(l));
        assertEquals(Action.ORPHANED, items.get(0).action);
        assertEquals("gone", items.get(0).reason);
    }

    @Test
    public void diskTiersAndMemoryAreWrittenAsPlainStrings() {
        VmSnapshot vm = AssetTestSupport.vm(VM1, "web1");
        vm.ramMb = 1536;
        java.util.Map<String, String> a = AssetAttributes.of(vm, "customer", null);
        assertEquals("250", a.get(AssetAttributes.DISK_GB));
        assertEquals("50", a.get(AssetAttributes.DISK_SSD));
        assertEquals("200", a.get(AssetAttributes.DISK_PREMIUM_HDD));
        assertEquals("0", a.get(AssetAttributes.DISK_STANDARD_HDD));
        assertEquals("1.50", a.get(AssetAttributes.RAM_GB));
        assertEquals(AssetAttributes.DISK_SSD, AssetAttributes.tierOf("Standard SSD"));
        assertEquals(AssetAttributes.DISK_PREMIUM_HDD, AssetAttributes.tierOf("Premium HDD"));
        assertEquals(AssetAttributes.DISK_STANDARD_HDD, AssetAttributes.tierOf("Standard HDD"));
        assertEquals("other", AssetAttributes.tierOf("Custom"));
    }

    @Test
    public void indexIgnoresAssetsOfOtherTypesEvenIfTheServerIgnoredTheTypeFilter() {
        JsonNode other = AssetTestSupport.haloAsset(1, "x", 1, 1L, false).put("assettype_id", 145);
        HaloAssetIndex idx = HaloAssetIndex.scan(new FakeHalo() {
            {
                assets.add(other);
                assets.add(AssetTestSupport.haloAsset(2, VM1, 716, 42L, false));
            }
        }, AssetTestSupport.TYPE_ID);
        assertEquals(1, idx.size());
        assertNotNull(idx.byId(2));
        assertTrue(idx.isComplete());
    }
}
