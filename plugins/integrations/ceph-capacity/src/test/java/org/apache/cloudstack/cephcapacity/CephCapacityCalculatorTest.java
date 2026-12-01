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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.cephcapacity.api.response.CephCapacityResponse;
import org.apache.cloudstack.cephcapacity.api.response.CephDeviceClassResponse;
import org.apache.cloudstack.cephcapacity.api.response.CephOtherPoolResponse;
import org.apache.cloudstack.cephcapacity.api.response.CephTierResponse;
import org.junit.Assert;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Production fixtures recorded 2 Dec 2026 00:27 AWST: Dashboard REST pools/profiles/rules, the active mgr's
 * Prometheus per-class totals and CloudStack listStoragePools. Expected figures come from a hand reconciliation of
 * `ceph df detail`, `osd pool ls detail`, `osd crush rule dump` and the EC profiles taken 30 s later, so they agree
 * within a few GiB of live drift.
 */
public class CephCapacityCalculatorTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final double TIB = 1024.0 * 1024 * 1024 * 1024;

    static String resource(String name) throws IOException {
        try (InputStream in = CephCapacityCalculatorTest.class.getResourceAsStream("/cephcapacity/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static CephSnapshot snapshot() throws IOException {
        CephSnapshot s = new CephSnapshot();
        s.parsePools(MAPPER.readTree(resource("pool.json")));
        s.parseEcProfiles(MAPPER.readTree(resource("ec_profiles.json")));
        s.parseCrushRules(MAPPER.readTree(resource("crush_rules.json")));
        Assert.assertTrue(s.parsePrometheus(resource("metrics-active.txt")));
        return s;
    }

    static List<CephCapacityCalculator.CsPool> csPools() throws IOException {
        List<CephCapacityCalculator.CsPool> out = new ArrayList<>();
        for (JsonNode n : MAPPER.readTree(resource("cloudstack-pools.json"))) {
            CephCapacityCalculator.CsPool p = new CephCapacityCalculator.CsPool();
            p.uuid = n.path("name").asText();
            p.name = n.path("name").asText();
            p.path = n.path("path").asText();
            p.hostScope = "HOST".equals(n.path("scope").asText());
            String backing = n.path("externalBacking").asText(null);
            p.rbd = "RBD".equals(n.path("type").asText()) || CephCapacityCalculator.isExternalRbd(backing);
            p.dataPoolDetail = CephCapacityCalculator.dataPoolFromDetails(n.path("rbd_default_data_pool").asText(null), backing);
            p.capacityBytes = n.path("capacitybytes").asLong();
            p.usedBytes = n.path("usedbytes").asLong();
            p.allocatedBytes = n.path("allocatedbytes").asLong();
            out.add(p);
        }
        return out;
    }

    static void near(String what, double expectedTib, long actualBytes) {
        Assert.assertEquals(what, expectedTib, actualBytes / TIB, 0.02);
    }

    @Test
    public void reconcilesWithHandCephDf() throws IOException {
        CephCapacityResponse r = CephCapacityCalculator.compute(snapshot(), csPools(), Collections.singleton("ext-qnap-nfs"));
        Map<String, CephDeviceClassResponse> byName = new HashMap<>();
        for (CephDeviceClassResponse c : r.getDeviceClasses()) {
            byName.put(c.getName(), c);
        }
        Assert.assertEquals("ssd", r.getDeviceClasses().get(0).getName());
        Assert.assertEquals("10K", r.getDeviceClasses().get(1).getName());
        Assert.assertEquals("hdd", r.getDeviceClasses().get(2).getName());

        // hand reconciliation (TiB): total, raw used, committed, other raw
        near("ssd total", 85356338741248L / TIB, byName.get("ssd").getTotalBytes());
        near("ssd used", 31811093442560L / TIB, byName.get("ssd").getUsedRawBytes());
        near("ssd committed", 75383880524559L / TIB, byName.get("ssd").getCommittedBytes());
        near("ssd other", 2325533570177L / TIB, byName.get("ssd").getOtherRawBytes());
        near("10K committed", 74471684786951L / TIB, byName.get("10K").getCommittedBytes());
        near("10K other", 3770239751L / TIB, byName.get("10K").getOtherRawBytes());
        near("hdd used", 412168038817792L / TIB, byName.get("hdd").getUsedRawBytes());
        near("hdd committed", 419082824012724L / TIB, byName.get("hdd").getCommittedBytes());
        near("hdd other", 327583914480564L / TIB, byName.get("hdd").getOtherRawBytes());

        CephTierResponse ec22 = null;
        for (CephTierResponse t : byName.get("ssd").getTiers()) {
            if ("rbd.p3.ssd.ec22".equals(t.getCephPool())) {
                ec22 = t;
            }
        }
        Assert.assertNotNull(ec22);
        Assert.assertEquals("rbd.p3.ssd.ec22,ext-p3.ssd.ec22", ec22.getStoragePools());
        Assert.assertEquals(2.0, ec22.getFactor(), 1e-9);
        Assert.assertEquals(1, byName.get("10K").getTiers().size());
        Assert.assertEquals(1.5, byName.get("10K").getTiers().get(0).getFactor(), 1e-9);
        Assert.assertEquals("rbd.p0.hdd.ec42.data", byName.get("hdd").getTiers().get(0).getCephPool());
        Assert.assertEquals("rbd.p0.hdd.ec42.data,ext-p0.hdd.ec42", byName.get("hdd").getTiers().get(0).getStoragePools());
        Assert.assertNull(r.getUnmappedPools());

        List<String> others = new ArrayList<>();
        for (CephOtherPoolResponse o : r.getOtherPools()) {
            others.add(o.getName());
        }
        Assert.assertEquals(List.of("ext-hv-vDisk1", "ext-hv-vDisk2", "ext-hv-vDisk3", "ext-hv-vDisk4"), others);
    }

    @Test
    public void factorsAndClassesFromRulesAndProfiles() throws IOException {
        CephSnapshot s = snapshot();
        Assert.assertEquals(3.0, s.factorOf(s.pools.get("rbd.cloudstack.p3.ssd.replicated")), 1e-9);
        Assert.assertEquals(9.0 / 7.0, s.factorOf(s.pools.get("p2.rgw.buckets.data-ec72.hdd")), 1e-9);
        Assert.assertEquals("ssd", s.classOf(s.pools.get("rbd.p3.ssd.ec22")));
        // hybrid rule: first class-restricted take (vocus-p3~ssd)
        Assert.assertEquals("ssd", s.classOf(s.pools.get("rbd.cloudstack.p0.ssd-10k.replicated")));
        // rule takes the whole default root and the profile names no class: spans classes
        Assert.assertNull(s.classOf(s.pools.get("p2.rgw.buckets.data")));
        Assert.assertNull(s.classOf(s.pools.get(".mgr")));
    }

    @Test
    public void unknownCephPoolIsReportedNotGuessed() throws IOException {
        CephCapacityCalculator.CsPool p = new CephCapacityCalculator.CsPool();
        p.name = "ext-missing";
        p.uuid = "x";
        p.rbd = true;
        p.path = "missing";
        p.dataPoolDetail = CephCapacityCalculator.dataPoolFromDetails(null, "rbd/missing.meta/missing/");
        CephCapacityResponse r = CephCapacityCalculator.compute(snapshot(), List.of(p), Collections.emptySet());
        Assert.assertEquals("ext-missing", r.getUnmappedPools());
    }

    @Test
    public void standbyMgrMetricsAreRejected() {
        Assert.assertFalse(new CephSnapshot().parsePrometheus(""));
        Assert.assertFalse(new CephSnapshot().parsePrometheus("ceph_health_status 0.0\n"));
    }

    @Test
    public void noSnapshotStillListsOtherPools() throws IOException {
        CephCapacityResponse r = CephCapacityCalculator.compute(null, csPools(), Collections.singleton("EXT-QNAP-NFS"));
        Assert.assertNull(r.getDeviceClasses());
        Assert.assertEquals(4, r.getOtherPools().size());
    }
}
