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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Renders the Prometheus text for {@code /metrics} from the rows the poller keeps current, so every management server answers the same and
 * a scrape never talks to a guest. Labels: {@code server} (uuid), {@code name} (the file server's name), {@code domain} (domain name).
 */
public final class MetricsRenderer {
    private static final Logger LOG = LogManager.getLogger(MetricsRenderer.class);
    static final List<String> DIRECTORY_STATES = List.of("not_joined", "joining", "joined", "degraded", "unreachable", "failed");
    private static final ObjectMapper JSON = new ObjectMapper();

    private MetricsRenderer() {
    }

    public static String render(List<HealthTarget> targets, List<HealthContributor> contributors) {
        Map<String, List<String>> series = new LinkedHashMap<>();
        for (HealthTarget t : targets) {
            String[] base = {"server", t.uuid, "name", t.name, "domain", t.domainName};
            if (t.polled() && ("ok".equals(t.health) || "degraded".equals(t.health) || "down".equals(t.health))) {
                add(series, "fileshares_up", "down".equals(t.health) ? 0 : 1, base);
            }
            if (t.directoryState != null) {
                for (String state : DIRECTORY_STATES) {
                    add(series, "fileshares_directory_state", state.equals(t.directoryState) ? 1 : 0, concat(base, "state", state));
                }
            }
            if (t.capacityBytes != null) {
                add(series, "fileshares_capacity_bytes", t.capacityBytes, base);
            }
            if (t.usedBytes != null) {
                add(series, "fileshares_used_bytes", t.usedBytes, base);
            }
            if (t.lastSeen != null) {
                add(series, "fileshares_last_seen_timestamp_seconds", t.lastSeen.getEpochSecond(), base);
            }
            Double sessions = smbSessions(t.lastStatusJson);
            if (sessions != null) {
                add(series, "fileshares_smb_sessions", sessions, base);
            }
            for (HealthContributor c : contributors) {
                try {
                    for (HealthContributor.Gauge g : c.gauges(t)) {
                        add(series, g.name, g.value, concat(base, g.labels));
                    }
                } catch (RuntimeException e) {
                    LOG.warn("A File Shares health contributor failed for {}: {}", t.uuid, e.getMessage());
                }
            }
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, List<String>> e : series.entrySet()) {
            out.append("# TYPE ").append(e.getKey()).append(" gauge\n");
            for (String line : e.getValue()) {
                out.append(line).append('\n');
            }
        }
        return out.toString();
    }

    /** {@code smb_sessions} in the agent's status JSON, when the flavour reports it. */
    static Double smbSessions(String statusJson) {
        if (statusJson == null || statusJson.isEmpty()) {
            return null;
        }
        try {
            JsonNode n = JSON.readTree(statusJson).get("smb_sessions");
            return n != null && n.isNumber() ? n.asDouble() : null;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    private static void add(Map<String, List<String>> series, String name, double value, String... labels) {
        StringBuilder b = new StringBuilder(name).append('{');
        for (int i = 0; i + 1 < labels.length; i += 2) {
            if (i > 0) {
                b.append(',');
            }
            b.append(labels[i]).append("=\"").append(escape(labels[i + 1])).append('"');
        }
        b.append("} ").append(number(value));
        series.computeIfAbsent(name, k -> new ArrayList<>()).add(b.toString());
    }

    private static String number(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v);
    }

    static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    private static String[] concat(String[] a, String... b) {
        String[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
