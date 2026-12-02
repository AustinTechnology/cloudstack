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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Proxmox NIC lines ({@code virtio=BC:24:11:AA:BB:CC,bridge=vmbr0,tag=1100,link_down=0}) and the isolation rule of DESIGN 6.1: every NIC of a lab
 * VM sits on the lab bridge with the lab tag, and none is a trunk. Pure string work, so the rule that keeps a restored domain controller away from a
 * real one is tested without a hypervisor.
 */
public final class NicRules {
    private static final Pattern NET_KEY = Pattern.compile("^net(\\d+)$");
    private static final Set<String> OPTION_KEYS = new HashSet<>(Arrays.asList("bridge", "tag", "trunks", "firewall", "link_down", "macaddr", "mtu", "queues", "rate",
            "model"));

    private NicRules() {
    }

    /** The {@code netN} entries of a VM config, ordered by N. */
    public static Map<String, String> nics(JsonNode config) {
        Map<Integer, String> byIndex = new TreeMap<>();
        for (Iterator<String> it = config.fieldNames(); it.hasNext();) {
            String key = it.next();
            java.util.regex.Matcher m = NET_KEY.matcher(key);
            if (m.matches()) {
                byIndex.put(Integer.parseInt(m.group(1)), key);
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : byIndex.values()) {
            out.put(key, config.get(key).asText());
        }
        return out;
    }

    /** The options of one NIC line in order. The device model keeps its name as the key ({@code virtio} to the MAC). */
    static Map<String, String> parse(String nic) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String token : nic.split(",")) {
            String t = token.trim();
            if (t.isEmpty()) {
                continue;
            }
            int eq = t.indexOf('=');
            if (eq < 0) {
                out.put(t, "");
            } else {
                out.put(t.substring(0, eq).trim(), t.substring(eq + 1).trim());
            }
        }
        return out;
    }

    /** True for the first token of a NIC line, {@code <model>=<mac>}: any key that is not an option. */
    private static boolean isModel(String key) {
        return !OPTION_KEYS.contains(key);
    }

    /**
     * The same NIC on the lab bridge and tag. The device model and MAC are kept; {@code trunks} is dropped (a trunk NIC would carry other VLANs),
     * and the link is connected, which is safe because the VM is powered off and {@code verifyIsolated} runs before it is powered on.
     */
    public static String retag(String nic, String bridge, int vlan) {
        Map<String, String> in = parse(nic);
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> e : in.entrySet()) {
            String k = e.getKey();
            if (isModel(k)) {
                parts.add(e.getValue().isEmpty() ? k : k + "=" + e.getValue());
            }
        }
        if (parts.isEmpty() && !in.containsKey("model")) {
            parts.add("virtio");
        }
        parts.add("bridge=" + bridge);
        parts.add("tag=" + vlan);
        for (Map.Entry<String, String> e : in.entrySet()) {
            String k = e.getKey();
            if (k.equals("model") || k.equals("firewall") || k.equals("macaddr") || k.equals("mtu") || k.equals("queues") || k.equals("rate")) {
                parts.add(k + "=" + e.getValue());
            }
        }
        parts.add("link_down=0");
        return String.join(",", parts);
    }

    /** Why a NIC is not on the lab VLAN, or null when it is. */
    public static String problem(String key, String nic, String bridge, int vlan) {
        Map<String, String> o = parse(nic);
        if (o.containsKey("trunks")) {
            return key + " is a trunk (" + o.get("trunks") + ")";
        }
        String tag = o.get("tag");
        if (tag == null || !tag.equals(String.valueOf(vlan))) {
            return key + " has " + (tag == null ? "no VLAN tag" : "tag " + tag) + ", not " + vlan;
        }
        String b = o.get("bridge");
        if (b == null || !b.equals(bridge)) {
            return key + " is on bridge " + (b == null ? "(none)" : b) + ", not " + bridge;
        }
        return null;
    }

    /** The first problem among all NICs of a config, or null when every NIC carries the lab tag on the lab bridge. */
    public static String firstProblem(JsonNode config, String bridge, int vlan) {
        for (Map.Entry<String, String> e : nics(config).entrySet()) {
            String p = problem(e.getKey(), e.getValue(), bridge, vlan);
            if (p != null) {
                return p;
            }
        }
        return null;
    }
}
