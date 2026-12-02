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
package org.apache.cloudstack.recoverylabs.restore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.List;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabRestorePointResponse;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabTargetResponse;
import org.junit.Test;

import com.cloud.dc.ClusterVO;
import com.cloud.dc.dao.ClusterDao;
import com.google.gson.Gson;

/** The six commands' logic: validation, the encrypted write-only secret, readiness stored by the test, delete rules and restore point browsing. */
public class RestoreManagerTest {

    /** A response field as the API serialiser would write it. */
    static String f(Object response, String key) {
        com.google.gson.JsonElement e = new Gson().toJsonTree(response).getAsJsonObject().get(key);
        return e == null ? null : e.getAsString();
    }

    private static class World {
        final Fixture f = new Fixture();
        final MemTargetStore store = new MemTargetStore();
        final RlAccess access = mock(RlAccess.class);
        final ClusterDao clusters = mock(ClusterDao.class);
        final RestoreManagerImpl mgr = new RestoreManagerImpl();

        World() throws Exception {
            TargetCatalogImpl catalog = new TargetCatalogImpl(store, TargetCatalogTest.CODEC, f.pves);
            ClusterVO c = mock(ClusterVO.class);
            when(c.getId()).thenReturn(12L);
            when(c.getUuid()).thenReturn("cluster-uuid");
            when(c.getName()).thenReturn("P3-Cluster03");
            when(clusters.findByUuid("cluster-uuid")).thenReturn(c);
            when(clusters.findById(12L)).thenReturn(c);
            when(access.callerUserId()).thenReturn(1L);
            inject("store", store);
            inject("codec", TargetCatalogTest.CODEC);
            inject("access", access);
            inject("history", f.historyService);
            inject("catalog", catalog);
            inject("tester", new TargetTester(f.pves, f.veeams, f.sources, f.settings));
            inject("sources", f.sources);
            inject("veeams", f.veeams);
            inject("settings", f.settings);
            inject("clusterDao", clusters);
        }

        void inject(String field, Object v) throws Exception {
            Field x = RestoreManagerImpl.class.getDeclaredField(field);
            x.setAccessible(true);
            x.set(mgr, v);
        }

        RecoveryLabRestoreService.TargetParams params() {
            RecoveryLabRestoreService.TargetParams p = new RecoveryLabRestoreService.TargetParams();
            p.name = "P3-Cluster03 labs";
            p.clusterId = "cluster-uuid";
            p.pveApi = "https://p3-hv03.example:8006/";
            p.tokenId = "lab@pve!rl";
            p.tokenSecret = "not-a-real-secret";
            return p;
        }
    }

    @Test
    public void addStoresTheSecretEncryptedAndNeverReturnsIt() throws Exception {
        World w = new World();
        RecoveryLabTargetResponse r = w.mgr.addTarget(w.params());
        TargetRow t = w.store.find(Long.parseLong(f(r, "targetid")));
        assertNotNull(t);
        assertNotEquals("stored encrypted", "not-a-real-secret", t.tokenSecretEnc);
        assertTrue(t.tokenSecretEnc.startsWith("enc("));
        assertEquals("a trailing slash is dropped", "https://p3-hv03.example:8006", t.pveApi);
        assertEquals("the defaults of DESIGN 3.2", "recoverylabs", t.pool);
        assertEquals(990000, t.vmidMin);
        assertEquals(990999, t.vmidMax);
        assertEquals("recoverylabs", t.tag);
        assertEquals("veeam-restore", t.stagingStorage);
        assertEquals(2, t.maxConcurrentRuns);
        assertEquals(Long.valueOf(12), t.clusterId);
        assertEquals("Unknown", t.readiness);
        String json = new Gson().toJson(r);
        assertFalse("the secret is not in the response: " + json, json.contains("not-a-real-secret") || json.contains("enc("));
        assertTrue(json.contains("\"hastokensecret\":true"));
        assertTrue("friendly name next to the UUID", json.contains("\"clustername\":\"P3-Cluster03\"") && json.contains("\"clusterid\":\"cluster-uuid\""));
        assertEquals("pve-ir", f(r, "driver"));
        assertTrue(w.f.history.get(0).startsWith("target " + t.uuid + " CREATED"));
        assertFalse("History never carries the secret", w.f.history.toString().contains("not-a-real-secret"));
    }

    @Test
    public void addRefusesWhatCannotWork() throws Exception {
        World w = new World();
        java.util.Map<String, java.util.function.Consumer<RecoveryLabRestoreService.TargetParams>> bad = new java.util.LinkedHashMap<>();
        bad.put("no name", p -> p.name = "");
        bad.put("api without scheme", p -> p.pveApi = "p3-hv03:8006");
        bad.put("token id without realm", p -> p.tokenId = "lab");
        bad.put("no token secret", p -> p.tokenSecret = "");
        bad.put("pool with a space", p -> p.pool = "a b");
        bad.put("vmid below 100", p -> p.vmidMin = 5);
        bad.put("range backwards", p -> {
            p.vmidMin = 2000;
            p.vmidMax = 1000;
        });
        bad.put("template not a vmid", p -> p.verifierTemplate = "x");
        bad.put("unknown cluster", p -> p.clusterId = "nope");
        bad.put("unknown kind", p -> p.kind = "esx");
        bad.put("too many runs", p -> p.maxConcurrentRuns = 50);
        for (java.util.Map.Entry<String, java.util.function.Consumer<RecoveryLabRestoreService.TargetParams>> b : bad.entrySet()) {
            RecoveryLabRestoreService.TargetParams p = w.params();
            b.getValue().accept(p);
            try {
                w.mgr.addTarget(p);
                fail("accepted " + b.getKey());
            } catch (ServerApiException e) {
                // expected
            }
        }
        assertTrue("nothing was stored", w.store.list().isEmpty());
    }

    @Test
    public void updateKeepsTheSecretWhenOmittedAndForgetsReadinessWhenTheConnectionChanges() throws Exception {
        World w = new World();
        RecoveryLabTargetResponse added = w.mgr.addTarget(w.params());
        TargetRow t = w.store.find(Long.parseLong(f(added, "targetid")));
        String enc = t.tokenSecretEnc;
        t.readiness = "Ready";
        t.readinessDetail = "OK: all";

        RecoveryLabRestoreService.TargetParams p = new RecoveryLabRestoreService.TargetParams();
        p.maxConcurrentRuns = 3;
        w.mgr.updateTarget(t.uuid, p);
        assertEquals("a runs cap change does not need a new test", "Ready", t.readiness);
        assertEquals(3, t.maxConcurrentRuns);
        assertEquals(enc, t.tokenSecretEnc);

        p = new RecoveryLabRestoreService.TargetParams();
        p.stagingStorage = "other-storage";
        p.vmidMax = 990500;
        w.mgr.updateTarget(t.uuid, p);
        assertEquals("other-storage", t.stagingStorage);
        assertEquals(990500, t.vmidMax);
        assertEquals("the connection or markers changed: not tested any more", "Unknown", t.readiness);
        assertEquals(enc, t.tokenSecretEnc);

        p = new RecoveryLabRestoreService.TargetParams();
        p.tokenSecret = "another-fake-secret";
        w.mgr.updateTarget(t.uuid, p);
        assertNotEquals(enc, t.tokenSecretEnc);
        assertTrue(w.f.history.stream().anyMatch(h -> h.contains("UPDATED Changed tokensecret")));
        assertFalse(w.f.history.toString().contains("another-fake-secret"));
    }

    @Test
    public void aTargetIsFoundByUuidOrByItsNumericId() throws Exception {
        World w = new World();
        RecoveryLabTargetResponse r = w.mgr.addTarget(w.params());
        assertEquals(1, w.mgr.listTargets(null).size());
        assertEquals(1, w.mgr.listTargets(f(r, "targetid")).size());
        assertEquals(1, w.mgr.listTargets(w.store.list().get(0).uuid).size());
        assertEquals(0, w.mgr.listTargets("nothing").size());
        assertEquals("core's createRecoveryLab takes the numeric id", "1", f(r, "targetid"));
        assertNotNull(w.mgr.testTarget("1"));
        try {
            w.mgr.testTarget("999");
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("Unknown target"));
        }
    }

    @Test
    public void theWorkerIsSetByTheUuidListRecoveryLabWorkersReturns() throws Exception {
        World w = new World();
        w.store.workers.put("5d0c9a6e-0000-4000-8000-000000000007", 7L);
        RecoveryLabRestoreService.TargetParams p = w.params();
        p.workerId = "5d0c9a6e-0000-4000-8000-000000000007";
        RecoveryLabTargetResponse r = w.mgr.addTarget(p);
        TargetRow t = w.store.find(Long.parseLong(f(r, "targetid")));
        assertEquals(Long.valueOf(7L), t.workerId);
        assertEquals("the response names the worker as the UI lists it", "5d0c9a6e-0000-4000-8000-000000000007", f(r, "workerid"));

        p = new RecoveryLabRestoreService.TargetParams();
        p.workerId = "7";
        try {
            w.mgr.updateTarget(t.uuid, p);
            fail("the internal id is not an API id");
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("is not a lab worker"));
        }
        assertEquals(Long.valueOf(7L), t.workerId);

        p = new RecoveryLabRestoreService.TargetParams();
        p.workerId = " ";
        w.mgr.updateTarget(t.uuid, p);
        assertNull("blank clears: the collector then uses the only Ready worker", t.workerId);
    }

    @Test
    public void deleteRefusesATargetALabStillUses() throws Exception {
        World w = new World();
        RecoveryLabTargetResponse r = w.mgr.addTarget(w.params());
        long id = Long.parseLong(f(r, "targetid"));
        w.store.inUse.add(id);
        try {
            w.mgr.deleteTarget(w.store.find(id).uuid);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("A lab still uses this target"));
        }
        assertNotNull(w.store.find(id));
        w.store.inUse.clear();
        w.mgr.deleteTarget(w.store.find(id).uuid);
        assertNull(w.store.find(id));
    }

    @Test
    public void testStoresReadinessWithTheReasonsAndTheNodes() throws Exception {
        World w = new World();
        RecoveryLabTargetResponse added = w.mgr.addTarget(w.params());
        TargetRow t = w.store.find(Long.parseLong(f(added, "targetid")));
        t.stagingStorage = "veeam-restore";
        t.restoreStorage = "p0.hdd";
        t.verifierTemplate = "9000";
        RecoveryLabTargetResponse r = w.mgr.testTarget(t.uuid);
        assertEquals(f(r, "readinessdetail"), "Ready", t.readiness);
        assertNotNull(t.lastTested);
        assertEquals("p3-hv03, p3-hv05", f(r, "nodes"));
        assertTrue(t.readinessDetail.contains("OK: Proxmox API answers"));
        assertTrue(t.readinessDetail.contains("WARN: Restore storage p0.hdd is Ceph"));

        w.f.pve.perms.get("/pool/recoverylabs").remove("VM.Allocate");
        r = w.mgr.testTarget(t.uuid);
        assertEquals("Not ready", t.readiness);
        assertTrue(t.readinessDetail.contains("FAIL: The token lacks VM.Allocate"));
        assertTrue(w.f.history.stream().anyMatch(h -> h.contains("TESTED Not ready (was Ready)")));
    }

    @Test
    public void aTestThatCannotRunIsReportedNotThrown() throws Exception {
        World w = new World();
        RecoveryLabTargetResponse added = w.mgr.addTarget(w.params());
        w.f.pve.failures.put("GET /version", "Proxmox API GET /version failed with HTTP 500");
        w.mgr.testTarget(f(added, "targetid"));
        TargetRow t = w.store.list().get(0);
        assertEquals("Not ready", t.readiness);
        assertTrue(t.readinessDetail.startsWith("FAIL:"));
    }

    @Test
    public void listRestorePointsIsNewestFirstWithAgeAndTheFriendlyNames() throws Exception {
        World w = new World();
        List<RecoveryLabRestorePointResponse> l = w.mgr.listRestorePoints("source-uuid", "bo-1");
        assertEquals(3, l.size());
        assertEquals("rp-3", f(l.get(0), "id"));
        assertEquals("rp-1", f(l.get(2), "id"));
        assertEquals("dg-claude01", f(l.get(0), "backupobjectname"));
        assertEquals("p2-vbr01", f(l.get(0), "sourcename"));
        assertEquals("ProxmoxVE", f(l.get(0), "platform"));
        assertTrue(Long.parseLong(f(l.get(0), "agehours")) < Long.parseLong(f(l.get(2), "agehours")));
        try {
            w.mgr.listRestorePoints("nope", "bo-1");
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("Unknown source"));
        }
        try {
            w.mgr.listRestorePoints("source-uuid", " ");
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("backupobjectid is required"));
        }
    }
}
