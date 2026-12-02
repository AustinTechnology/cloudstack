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

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;

/**
 * {@code TargetCatalog} over {@code rl_target}. A {@code TargetRef} carries the keys of {@link TargetConfig}; the token secret is decrypted here and
 * lives only in that in-memory map. Capacity is what the hypervisor reports (DESIGN 4.5), never CloudStack's allocation.
 */
public class TargetCatalogImpl implements TargetCatalog {
    @Inject
    private TargetStore store;
    @Inject
    private SecretCodec codec;
    @Inject
    private PveFactory pves;

    public TargetCatalogImpl() {
    }

    public TargetCatalogImpl(TargetStore store, SecretCodec codec, PveFactory pves) {
        this.store = store;
        this.codec = codec;
        this.pves = pves;
    }

    /** The view core and the other lanes see. */
    public TargetRef ref(TargetRow r) {
        TargetRef t = new TargetRef();
        t.id = r.id;
        t.uuid = r.uuid;
        t.name = r.name;
        t.kind = "kvm".equals(r.kind) ? TargetKind.KVM : TargetKind.PROXMOX;
        t.clusterId = r.clusterId;
        t.maxConcurrentRuns = r.maxConcurrentRuns;
        put(t, TargetConfig.PVE_API, r.pveApi);
        put(t, TargetConfig.PVE_TOKEN_ID, r.tokenId);
        put(t, TargetConfig.PVE_TOKEN_SECRET, r.tokenSecretEnc == null ? null : codec.decrypt(r.tokenSecretEnc));
        put(t, TargetConfig.PVE_VALIDATE_SSL, String.valueOf(r.validateSsl));
        put(t, TargetConfig.POOL, r.pool);
        put(t, TargetConfig.VMID_MIN, String.valueOf(r.vmidMin));
        put(t, TargetConfig.VMID_MAX, String.valueOf(r.vmidMax));
        put(t, TargetConfig.TAG, r.tag);
        put(t, TargetConfig.BRIDGE, r.bridge);
        put(t, TargetConfig.STAGING_STORAGE, r.stagingStorage);
        put(t, TargetConfig.RESTORE_STORAGE, r.restoreStorage);
        put(t, TargetConfig.VERIFIER_TEMPLATE, r.verifierTemplate);
        put(t, TargetConfig.WORKER_ID, r.workerId == null ? null : String.valueOf(r.workerId));
        return t;
    }

    private static void put(TargetRef t, String key, String value) {
        if (value != null && !value.isEmpty()) {
            t.config.put(key, value);
        }
    }

    @Override
    public TargetRef find(long id) {
        TargetRow r = store.find(id);
        return r == null ? null : ref(r);
    }

    @Override
    public List<TargetRef> list() {
        List<TargetRef> out = new ArrayList<>();
        for (TargetRow r : store.list()) {
            out.add(ref(r));
        }
        return out;
    }

    /**
     * Real free RAM is the sum of free memory of the online nodes. {@code runningLabRamMb} is what the lab VMs (any lab marker) will still claim
     * when they boot: their maximum memory less what they use now. Admission subtracts it from the free RAM, so a VM that is restored but not yet
     * booted counts, and a VM that already runs is not counted twice.
     */
    @Override
    public TargetCapacity capacity(TargetRef target) {
        if (target.kind != TargetKind.PROXMOX) {
            return null;
        }
        PveRest pve = pves.open(target);
        TargetCapacity c = new TargetCapacity();
        long free = 0;
        int online = 0;
        for (PveOps.Node n : PveOps.nodes(pve)) {
            if (n.online) {
                online++;
                free += Math.max(0, n.maxMemMb - n.memMb);
            }
        }
        c.freeRamMb = online == 0 ? -1 : free;
        int pool = 0;
        long pending = 0;
        int min = Integer.parseInt(target.config.getOrDefault(TargetConfig.VMID_MIN, "990000"));
        int max = Integer.parseInt(target.config.getOrDefault(TargetConfig.VMID_MAX, "990999"));
        String poolName = target.config.get(TargetConfig.POOL);
        for (PveOps.Vm vm : PveOps.vms(pve)) {
            if (!vm.template && (PveOps.inRange(vm.vmid, min, max) || (poolName != null && poolName.equals(vm.pool)) || PveOps.prefixed(vm.name))) {
                pool++;
                pending += Math.max(0, vm.maxMemMb - vm.memMb);
            }
        }
        c.runningLabRamMb = pending;
        List<PveOps.Storage> storages = PveOps.storages(pve);
        c.stagingFreeGb = freeOf(storages, target.config.get(TargetConfig.STAGING_STORAGE));
        c.restoreFreeGb = freeOf(storages, target.config.get(TargetConfig.RESTORE_STORAGE));
        c.detail = online + " node(s) online, " + pool + " lab VM(s) on the cluster";
        return c;
    }

    private static long freeOf(List<PveOps.Storage> storages, String name) {
        if (name == null) {
            return -1;
        }
        long best = -1;
        for (PveOps.Storage s : storages) {
            if (name.equals(s.name) && s.available) {
                best = Math.max(best, s.freeGb());
            }
        }
        return best;
    }
}
