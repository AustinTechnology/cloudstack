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
package org.apache.cloudstack.cephcapacity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.cephcapacity.api.response.CephCapacityResponse;
import org.apache.cloudstack.cephcapacity.api.response.CephDeviceClassResponse;
import org.apache.cloudstack.cephcapacity.api.response.CephOtherPoolResponse;
import org.apache.cloudstack.cephcapacity.api.response.CephTierResponse;

/**
 * Turns a Ceph snapshot plus the zone's CloudStack primary storage pools into the dashboard figures.
 *
 * Per device class: committed = sum over CloudStack data pools on the class of max(provisioned x factor, raw used)
 * + raw used by every other Ceph pool on the class (RGW, CephFS, .meta pools, ...).
 */
public final class CephCapacityCalculator {
    static final String RBD_DATA_POOL_DETAIL = "rbd_default_data_pool";

    private CephCapacityCalculator() {
    }

    /** The CloudStack side of one primary storage pool. */
    public static class CsPool {
        public String uuid;
        public String name;
        public boolean rbd;
        public boolean hostScope;
        public String path;
        public String dataPoolDetail;
        public long capacityBytes;
        public long usedBytes;
        public long allocatedBytes;
    }

    /**
     * Ceph data pool of a CloudStack registration, from its storage pool details: KVM erasure-coded registrations
     * are made on the replicated metadata pool and name the data pool in rbd_default_data_pool; External
     * registrations carry externalBacking = rbd/&lt;pool&gt;/&lt;data pool&gt;/. Otherwise the path is the pool.
     */
    static String dataPoolFromDetails(String rbdDefaultDataPool, String externalBacking) {
        if (rbdDefaultDataPool != null && !rbdDefaultDataPool.isEmpty()) {
            return rbdDefaultDataPool;
        }
        if (externalBacking != null && externalBacking.startsWith("rbd/")) {
            String[] parts = externalBacking.split("/");
            if (parts.length > 2 && !parts[2].isEmpty()) {
                return parts[2];
            }
            if (parts.length > 1 && !parts[1].isEmpty()) {
                return parts[1];
            }
        }
        return null;
    }

    static boolean isExternalRbd(String externalBacking) {
        return externalBacking != null && externalBacking.startsWith("rbd/");
    }

    static String cephPoolFor(CsPool p, CephSnapshot snap) {
        if (p.dataPoolDetail != null && snap.pools.containsKey(p.dataPoolDetail)) {
            return p.dataPoolDetail;
        }
        if (p.path != null && snap.pools.containsKey(p.path)) {
            return p.path;
        }
        return null;
    }

    public static CephCapacityResponse compute(CephSnapshot snap, List<CsPool> pools, Set<String> excludedNames) {
        Set<String> excluded = new HashSet<>();
        for (String s : excludedNames) {
            excluded.add(s.toLowerCase(Locale.ROOT));
        }
        CephCapacityResponse out = new CephCapacityResponse();
        List<CephOtherPoolResponse> others = new ArrayList<>();
        List<String> unmapped = new ArrayList<>();
        Map<String, CephTierResponse> tiers = new LinkedHashMap<>();
        for (CsPool p : pools) {
            if (p.hostScope || excluded.contains(p.name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (!p.rbd) {
                CephOtherPoolResponse o = new CephOtherPoolResponse();
                o.setId(p.uuid);
                o.setName(p.name);
                o.setTotalBytes(p.capacityBytes);
                o.setUsedBytes(p.usedBytes);
                o.setAllocatedBytes(p.allocatedBytes);
                others.add(o);
                continue;
            }
            String cephPool = snap == null ? null : cephPoolFor(p, snap);
            if (cephPool == null) {
                unmapped.add(p.name);
                continue;
            }
            CephTierResponse t = tiers.get(cephPool);
            if (t == null) {
                t = new CephTierResponse();
                t.setCephPool(cephPool);
                t.setStoragePools(p.name);
                t.setProvisionedBytes(0L);
                tiers.put(cephPool, t);
            } else {
                t.setStoragePools(t.getStoragePools() + "," + p.name);
            }
            t.setProvisionedBytes(t.getProvisionedBytes() + p.allocatedBytes);
        }
        others.sort(Comparator.comparing(CephOtherPoolResponse::getName));
        out.setOtherPools(others);
        out.setUnmappedPools(unmapped.isEmpty() ? null : String.join(",", unmapped));
        if (snap == null) {
            return out;
        }

        Map<String, CephDeviceClassResponse> classes = new LinkedHashMap<>();
        List<Map.Entry<String, CephSnapshot.ClassTotal>> totals = new ArrayList<>(snap.classTotals.entrySet());
        // Smallest (fastest, usually tightest) class first: ssd, 10K, hdd.
        totals.sort(Comparator.comparingLong(e -> e.getValue().totalBytes));
        for (Map.Entry<String, CephSnapshot.ClassTotal> e : totals) {
            CephDeviceClassResponse c = new CephDeviceClassResponse();
            c.setName(e.getKey());
            c.setTotalBytes(e.getValue().totalBytes);
            c.setUsedRawBytes(e.getValue().usedRawBytes);
            c.setOtherRawBytes(0L);
            c.setCommittedBytes(0L);
            c.setTiers(new ArrayList<>());
            classes.put(e.getKey(), c);
        }
        long unclassified = 0;
        for (CephSnapshot.Pool pool : snap.pools.values()) {
            String cls = snap.classOf(pool);
            CephDeviceClassResponse c = cls == null ? null : classes.get(cls);
            CephTierResponse t = tiers.get(pool.name);
            if (t != null) {
                Double factor = snap.factorOf(pool);
                t.setStoredBytes(pool.stored);
                t.setUsedRawBytes(pool.bytesUsed);
                t.setMaxAvailBytes(pool.maxAvail);
                t.setFactor(factor);
                long committed = factor == null ? pool.bytesUsed
                        : Math.max(Math.round(t.getProvisionedBytes() * factor), pool.bytesUsed);
                t.setCommittedBytes(committed);
            }
            if (c == null) {
                unclassified += pool.bytesUsed;
                continue;
            }
            if (t != null) {
                c.getTiers().add(t);
                c.setCommittedBytes(c.getCommittedBytes() + t.getCommittedBytes());
            } else {
                c.setOtherRawBytes(c.getOtherRawBytes() + pool.bytesUsed);
                c.setCommittedBytes(c.getCommittedBytes() + pool.bytesUsed);
            }
        }
        out.setDeviceClasses(new ArrayList<>(classes.values()));
        out.setUnclassifiedRawBytes(unclassified);
        out.setCollected(snap.collected);
        return out;
    }
}
