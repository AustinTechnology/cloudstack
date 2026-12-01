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

import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One read of the Ceph cluster: pools with their stats, EC profiles, CRUSH rule device classes
 * (from the Ceph Dashboard REST API) and per-device-class raw totals (from the mgr Prometheus module).
 */
public class CephSnapshot {

    public static class Pool {
        public String name;
        public boolean erasure;
        public int size;
        public String crushRule;
        public String ecProfile;
        public long stored;
        public long bytesUsed;
        public long maxAvail;
    }

    public static class EcProfile {
        public int k;
        public int m;
        public String deviceClass;
    }

    public static class ClassTotal {
        public long totalBytes;
        public long usedRawBytes;
    }

    final Map<String, Pool> pools = new LinkedHashMap<>();
    final Map<String, EcProfile> ecProfiles = new HashMap<>();
    /** CRUSH rule name to the device class of its first class-restricted take step; null for a rule without one. */
    final Map<String, String> ruleClasses = new HashMap<>();
    final Map<String, ClassTotal> classTotals = new LinkedHashMap<>();
    Date collected;
    String dashboardUrl;
    String prometheusUrl;

    public Map<String, Pool> getPools() {
        return pools;
    }

    public Map<String, ClassTotal> getClassTotals() {
        return classTotals;
    }

    public Date getCollected() {
        return collected;
    }

    /** Device class the pool's data lands on, or null for a pool whose rule spans classes. */
    public String classOf(Pool p) {
        String c = ruleClasses.get(p.crushRule);
        if (c != null) {
            return c;
        }
        if (p.erasure && p.ecProfile != null) {
            EcProfile e = ecProfiles.get(p.ecProfile);
            if (e != null && e.deviceClass != null && !e.deviceClass.isEmpty()) {
                return e.deviceClass;
            }
        }
        return null;
    }

    /** Raw bytes written per byte stored: the replica count, or (k+m)/k for erasure coding. Null when unknown. */
    public Double factorOf(Pool p) {
        if (!p.erasure) {
            return p.size > 0 ? (double) p.size : null;
        }
        EcProfile e = p.ecProfile == null ? null : ecProfiles.get(p.ecProfile);
        if (e == null || e.k <= 0) {
            return null;
        }
        return (double) (e.k + e.m) / e.k;
    }

    // ---- parsing ----

    /** GET /api/pool: replication, CRUSH rule and EC profile. Usage comes from Prometheus (see parsePrometheus). */
    void parsePools(JsonNode arr) {
        for (JsonNode n : arr) {
            Pool p = new Pool();
            p.name = n.path("pool_name").asText();
            p.erasure = "erasure".equals(n.path("type").asText());
            p.size = n.path("size").asInt();
            p.crushRule = n.path("crush_rule").asText(null);
            String prof = n.path("erasure_code_profile").asText("");
            p.ecProfile = prof.isEmpty() ? null : prof;
            pools.put(p.name, p);
        }
    }

    /** GET /api/erasure_code_profile */
    void parseEcProfiles(JsonNode arr) {
        for (JsonNode n : arr) {
            EcProfile e = new EcProfile();
            e.k = n.path("k").asInt();
            e.m = n.path("m").asInt();
            e.deviceClass = n.path("crush-device-class").asText("");
            ecProfiles.put(n.path("name").asText(), e);
        }
    }

    /** GET /api/crush_rule (v2.0). The class is the part after '~' of a take step's item (default~hdd); set_* steps are skipped. */
    void parseCrushRules(JsonNode arr) {
        for (JsonNode n : arr) {
            String cls = null;
            for (JsonNode step : n.path("steps")) {
                if (!"take".equals(step.path("op").asText())) {
                    continue;
                }
                String item = step.path("item_name").asText("");
                int i = item.indexOf('~');
                if (i >= 0 && i < item.length() - 1) {
                    cls = item.substring(i + 1);
                    break;
                }
            }
            ruleClasses.put(n.path("rule_name").asText(), cls);
        }
    }

    private static final Pattern SAMPLE = Pattern.compile("^([a-z_]+)\\{([^}]*)\\}\\s+(\\S+)");
    private static final Pattern LABEL = Pattern.compile("([a-z_]+)=\"([^\"]*)\"");

    private static Map<String, String> labels(String s) {
        Map<String, String> out = new HashMap<>();
        Matcher m = LABEL.matcher(s);
        while (m.find()) {
            out.put(m.group(1), m.group(2));
        }
        return out;
    }

    /**
     * Prometheus text from the active mgr: per-class raw totals and per-pool stored / bytes_used / max_avail (the
     * same figures as `ceph df`; the Dashboard's /api/pool?stats=true lagged `ceph df` by several TiB on a busy pool).
     * A standby mgr answers 200 with an empty body, so a body without per-class metrics returns false and the
     * caller tries the next mgr. Call after parsePools.
     */
    boolean parsePrometheus(String text) {
        Map<String, ClassTotal> found = new LinkedHashMap<>();
        Map<String, String> poolNames = new HashMap<>();
        Map<String, long[]> poolStats = new HashMap<>();
        for (String line : text.split("\n")) {
            if (!line.startsWith("ceph_cluster_by_class_") && !line.startsWith("ceph_pool_")) {
                continue;
            }
            Matcher m = SAMPLE.matcher(line.trim());
            if (!m.find()) {
                continue;
            }
            String metric = m.group(1);
            Map<String, String> l = labels(m.group(2));
            long v = (long) Double.parseDouble(m.group(3));
            if (metric.startsWith("ceph_cluster_by_class_") && l.containsKey("device_class")) {
                ClassTotal t = found.computeIfAbsent(l.get("device_class"), k -> new ClassTotal());
                if ("ceph_cluster_by_class_total_bytes".equals(metric)) {
                    t.totalBytes = v;
                } else if ("ceph_cluster_by_class_total_used_raw_bytes".equals(metric)) {
                    t.usedRawBytes = v;
                }
                continue;
            }
            String id = l.get("pool_id");
            if (id == null) {
                continue;
            }
            if ("ceph_pool_metadata".equals(metric)) {
                poolNames.put(id, l.get("name"));
                continue;
            }
            int idx = "ceph_pool_stored".equals(metric) ? 0 : "ceph_pool_bytes_used".equals(metric) ? 1 : "ceph_pool_max_avail".equals(metric) ? 2 : -1;
            if (idx >= 0) {
                poolStats.computeIfAbsent(id, k -> new long[3])[idx] = v;
            }
        }
        if (found.isEmpty()) {
            return false;
        }
        classTotals.clear();
        classTotals.putAll(found);
        for (Map.Entry<String, long[]> e : poolStats.entrySet()) {
            Pool p = pools.get(poolNames.get(e.getKey()));
            if (p != null) {
                p.stored = e.getValue()[0];
                p.bytesUsed = e.getValue()[1];
                p.maxAvail = e.getValue()[2];
            }
        }
        return true;
    }
}
