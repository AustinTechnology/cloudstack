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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.junit.Test;

/** TargetRef.config carries the TargetConfig keys, the decrypted secret only in memory, and capacity comes from the hypervisor. */
public class TargetCatalogTest {
    static final SecretCodec CODEC = new SecretCodec() {
        @Override
        public String encrypt(String plain) {
            return "enc(" + new StringBuilder(plain).reverse() + ")";
        }

        @Override
        public String decrypt(String stored) {
            return new StringBuilder(stored.substring(4, stored.length() - 1)).reverse().toString();
        }
    };

    private static TargetRow row() {
        TargetRow r = new TargetRow();
        r.name = "P3-Cluster03 labs";
        r.pveApi = "https://p3-hv03.example:8006";
        r.tokenId = "lab@pve!rl";
        r.tokenSecretEnc = CODEC.encrypt("not-a-real-secret");
        r.stagingStorage = "veeam-restore";
        r.restoreStorage = "p0.hdd";
        r.verifierTemplate = "9000";
        r.workerId = 4L;
        r.maxConcurrentRuns = 3;
        r.clusterId = 12L;
        return r;
    }

    @Test
    public void fillsTheTargetConfigKeysAndDecryptsTheSecretOnlyInMemory() {
        MemTargetStore store = new MemTargetStore();
        TargetRow r = row();
        store.insert(r);
        TargetCatalogImpl c = new TargetCatalogImpl(store, CODEC, t -> null);
        TargetRef t = c.find(r.id);
        assertNotNull(t);
        assertEquals(TargetKind.PROXMOX, t.kind);
        assertEquals(3, t.maxConcurrentRuns);
        assertEquals(Long.valueOf(12), t.clusterId);
        assertEquals("https://p3-hv03.example:8006", t.config.get(TargetConfig.PVE_API));
        assertEquals("lab@pve!rl", t.config.get(TargetConfig.PVE_TOKEN_ID));
        assertEquals("the secret is decrypted for the call", "not-a-real-secret", t.config.get(TargetConfig.PVE_TOKEN_SECRET));
        assertTrue("the stored value stays encrypted", r.tokenSecretEnc.startsWith("enc("));
        assertEquals("false", t.config.get(TargetConfig.PVE_VALIDATE_SSL));
        assertEquals("recoverylabs", t.config.get(TargetConfig.POOL));
        assertEquals("990000", t.config.get(TargetConfig.VMID_MIN));
        assertEquals("990999", t.config.get(TargetConfig.VMID_MAX));
        assertEquals("recoverylabs", t.config.get(TargetConfig.TAG));
        assertEquals("vmbr0", t.config.get(TargetConfig.BRIDGE));
        assertEquals("veeam-restore", t.config.get(TargetConfig.STAGING_STORAGE));
        assertEquals("p0.hdd", t.config.get(TargetConfig.RESTORE_STORAGE));
        assertEquals("9000", t.config.get(TargetConfig.VERIFIER_TEMPLATE));
        assertEquals("4", t.config.get(TargetConfig.WORKER_ID));
        assertNull(c.find(999));
        assertEquals(1, c.list().size());
    }

    @Test
    public void aKeyThatDoesNotApplyIsAbsent() {
        MemTargetStore store = new MemTargetStore();
        TargetRow r = new TargetRow();
        r.name = "kvm";
        r.kind = "kvm";
        store.insert(r);
        TargetRef t = new TargetCatalogImpl(store, CODEC, x -> null).find(r.id);
        assertEquals(TargetKind.KVM, t.kind);
        assertFalse(t.config.containsKey(TargetConfig.PVE_API));
        assertFalse(t.config.containsKey(TargetConfig.PVE_TOKEN_SECRET));
        assertFalse(t.config.containsKey(TargetConfig.RESTORE_STORAGE));
        assertNull("a KVM target has no Proxmox capacity", new TargetCatalogImpl(store, CODEC, x -> null).capacity(t));
    }

    @Test
    public void capacityIsWhatTheHypervisorReportsNotAllocation() {
        Fixture f = new Fixture();
        // hv03 has 100 GiB free, hv05 54 GiB; a lab VM that is restored but not booted still claims its RAM
        FakePve.V lab = f.pve.addVm(990070, "p3-hv03", "rl-9-a");
        lab.maxmem = 8 * Fixture.GIB;
        lab.mem = 0;
        FakePve.V running = f.pve.addVm(990071, "p3-hv05", "rl-9-b");
        running.status = "running";
        running.maxmem = 8 * Fixture.GIB;
        running.mem = 6 * Fixture.GIB;
        MemTargetStore store = new MemTargetStore();
        TargetRow r = row();
        store.insert(r);
        TargetCatalogImpl c = new TargetCatalogImpl(store, CODEC, t -> f.pve);
        TargetCapacity cap = c.capacity(c.find(r.id));
        assertEquals((128 - 28 + 64 - 10) * 1024L, cap.freeRamMb);
        assertEquals("8 GiB not yet claimed plus 2 GiB the running one will still claim", 10 * 1024L, cap.runningLabRamMb);
        assertEquals("1500 GiB free on the staging directory", 1500, cap.stagingFreeGb);
        assertEquals(60000, cap.restoreFreeGb);
        assertTrue(cap.detail, cap.detail.contains("2 node(s) online"));
    }

    @Test
    public void anOfflineNodeDoesNotCountAndNoNodeMeansUnknown() {
        Fixture f = new Fixture();
        f.pve.offline.add("p3-hv03");
        MemTargetStore store = new MemTargetStore();
        TargetRow r = row();
        store.insert(r);
        TargetCatalogImpl c = new TargetCatalogImpl(store, CODEC, t -> f.pve);
        assertEquals(54 * 1024L, c.capacity(c.find(r.id)).freeRamMb);
        f.pve.offline.add("p3-hv05");
        assertEquals(-1, c.capacity(c.find(r.id)).freeRamMb);
    }
}
