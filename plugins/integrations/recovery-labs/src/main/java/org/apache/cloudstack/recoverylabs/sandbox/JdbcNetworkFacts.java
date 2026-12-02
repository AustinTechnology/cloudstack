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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;
import org.apache.commons.lang3.StringUtils;

/** What CloudStack and the settings already use, read for {@code addRecoveryLabVlans} (DESIGN 6.1). Read-only over CloudStack's own tables. */
public class JdbcNetworkFacts implements VlanRules.NetworkFacts {
    private static final String Q_GUEST_RANGES = "SELECT name, vnet FROM cloud.physical_network WHERE removed IS NULL AND vnet IS NOT NULL";
    private static final String Q_NETWORKS = "SELECT name, broadcast_uri FROM cloud.networks WHERE removed IS NULL AND broadcast_uri IS NOT NULL";
    private static final String Q_PUBLIC = "SELECT vlan_id, vlan_type FROM cloud.vlan WHERE removed IS NULL";
    private static final String Q_TRAFFIC = "SELECT t.traffic_type AS traffic_type, t.vlan AS vlan, p.name AS name"
            + " FROM cloud.physical_network_traffic_types t JOIN cloud.physical_network p ON p.id = t.physical_network_id WHERE t.vlan IS NOT NULL";
    private static final Pattern URI_VLAN = Pattern.compile("^(?:vlan|pvlan)://(\\d{1,4})(?:\\D.*)?$|^(\\d{1,4})$");

    private final java.util.function.Supplier<String> reservedSetting;

    public JdbcNetworkFacts() {
        this(() -> SandboxConfig.ReservedVlans.value());
    }

    public JdbcNetworkFacts(java.util.function.Supplier<String> reservedSetting) {
        this.reservedSetting = reservedSetting;
    }

    /** The VLAN id in a {@code vlan://1005}, {@code pvlan://1005-i} or {@code 1005} value, or -1 (for {@code untagged}, {@code vxlan://} and so on). */
    static int vlanOf(String uri) {
        if (uri == null) {
            return -1;
        }
        Matcher m = URI_VLAN.matcher(uri.trim());
        if (!m.matches()) {
            return -1;
        }
        return Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
    }

    /** Ranges of a physical network's {@code vnet} text such as {@code 1001-1099} or {@code 100-200;300-400}. */
    static List<VlanRules.Range> ranges(String vnet, String label) {
        List<VlanRules.Range> out = new ArrayList<>();
        if (StringUtils.isBlank(vnet)) {
            return out;
        }
        for (String part : vnet.split("[,;]")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            try {
                int dash = p.indexOf('-');
                int lo = Integer.parseInt(dash < 0 ? p : p.substring(0, dash).trim());
                int hi = dash < 0 ? lo : Integer.parseInt(p.substring(dash + 1).trim());
                out.add(new VlanRules.Range(Math.min(lo, hi), Math.max(lo, hi), label));
            } catch (NumberFormatException e) {
                // a range CloudStack could not parse either: nothing to compare with
            }
        }
        return out;
    }

    @Override
    public List<VlanRules.Range> guestRanges() {
        List<VlanRules.Range> out = new ArrayList<>();
        for (Row r : RlDb.query(Q_GUEST_RANGES)) {
            out.addAll(ranges(r.str("vnet"), "physical network " + r.str("name")));
        }
        return out;
    }

    @Override
    public Map<Integer, String> networkVlans() {
        Map<Integer, String> out = new LinkedHashMap<>();
        for (Row r : RlDb.query(Q_NETWORKS)) {
            int v = vlanOf(r.str("broadcast_uri"));
            if (v > 0) {
                out.putIfAbsent(v, StringUtils.defaultIfBlank(r.str("name"), r.str("broadcast_uri")));
            }
        }
        return out;
    }

    @Override
    public Map<Integer, String> reservedVlans() {
        Map<Integer, String> out = new LinkedHashMap<>();
        for (Row r : RlDb.query(Q_PUBLIC)) {
            int v = vlanOf(r.str("vlan_id"));
            if (v > 0) {
                out.putIfAbsent(v, "a CloudStack " + StringUtils.defaultIfBlank(r.str("vlan_type"), "public") + " IP range uses it");
            }
        }
        for (Row r : RlDb.query(Q_TRAFFIC)) {
            int v = vlanOf(r.str("vlan"));
            if (v > 0) {
                out.putIfAbsent(v, "it carries " + r.str("traffic_type") + " traffic of " + r.str("name"));
            }
        }
        for (int v : VlanRules.parseLenient(reservedSetting.get())) {
            out.putIfAbsent(v, "listed in " + SandboxConfig.ReservedVlans.key() + " (management, storage or Ceph)");
        }
        return out;
    }
}
