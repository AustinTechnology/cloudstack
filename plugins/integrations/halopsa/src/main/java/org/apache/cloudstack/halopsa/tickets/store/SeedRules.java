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
package org.apache.cloudstack.halopsa.tickets.store;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Rule.Resolution;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The seed rules of DESIGN section 8.1, derived from the 34 days of {@code listAlerts} observed in production (29 Nov 2026). Ticket type 27 "Alert",
 * SLA 3 "AT: Standard" (P1 = 1 ... P4 = 4), every ticket internal-only until an admin sets {@code customer_visible}. Editable through the rule APIs.
 */
public final class SeedRules {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String UUID_RE = "([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})";
    private static final String ZONE_RE = "(?i)zone \\[([^\\]]+)\\]";
    private static final String SITE_RE = "(?i)^Site connection (?:down|issue|restored):\\s*(.+)$";

    private SeedRules() {
    }

    private static String json(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1] instanceof String[] ? Arrays.asList((String[]) kv[i + 1]) : kv[i + 1]);
        }
        try {
            return MAPPER.writeValueAsString(m);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String[] a(String... s) {
        return s;
    }

    public static List<Rule> rules() {
        List<Rule> l = new ArrayList<>();
        l.add(rule("VM unable to restart / deploy failure", 10, "alert",
                json("names", a("ALERT.USERVM"), "entity_type", "vm", "entity_regex", "(?:Unable to restart |\\[ID: )([^\\s\\]]+)"),
                Resolution.RESOURCE, 2, json("probe", "vm_running"), true,
                "Resource-scoped: a VM that resolves to no mapping raises nothing (P22). Recovers when the VM is Running."));
        l.add(rule("Site connection down or issue", 20, "alert",
                json("names", a("ALERT.SITE.CONNECTION"), "entity_type", "siteconnection", "subject_regex", "(?i)^Site connection (down|issue)", "entity_regex", SITE_RE, "key_regex", SITE_RE),
                Resolution.DOMAIN, 2, json("subject_regex", "(?i)^Site connection restored"), true, "Client of the connection's domain. Resolves on the restored alert."));
        l.add(rule("Host storage pool attach failure", 29, "alert",
                json("names", a("ALERT.COMPUTE.HOST"), "subject_regex", "(?i)Unable to attach storage pool", "entity_type", "host", "entity_regex", "(?:id:|uuid\\W{1,4})" + UUID_RE),
                Resolution.INTERNAL, 2, null, false, "A host that is Up can still fail to attach a pool, so the host_up probe must not close it. No auto-resolve."));
        l.add(rule("Host down, disconnected or HA action", 30, "alert",
                json("names", a("ALERT.COMPUTE.HOST", "ALERT.HA.ACTION"), "exclude_regex", "(?i)^Migration Complete", "entity_type", "host", "entity_regex", "(?:id:|uuid\\W{1,4})" + UUID_RE),
                Resolution.INTERNAL, 2, json("probe", "host_up"), true, "Resolves when the host is Up and Enabled. Migration-complete notices are not faults."));
        l.add(rule("Primary storage low", 40, "alert", json("names", a("ALERT.STORAGE")), Resolution.INTERNAL, 1, null, false, "P1. No auto-resolve."));
        l.add(rule("Capacity", 45, "alert",
                json("names", a("ALERT.MEMORY", "ALERT.CPU", "ALERT.STORAGE.ALLOCATED", "ALERT.STORAGE.LOCAL", "ALERT.STORAGE.SECONDARY", "ALERT.STORAGE.BACKUP", "ALERT.STORAGE.OBJECT",
                        "ALERT.NETWORK.PUBLICIP", "ALERT.NETWORK.PRIVATEIP", "ALERT.NETWORK.VLAN", "ALERT.NETWORK.DIRECTPUBLICIP", "ALERT.NETWORK.IPV6SUBNET")),
                Resolution.INTERNAL, 3, null, false, "Capacity thresholds. No auto-resolve."));
        l.add(rule("Console proxy VM", 50, "alert", json("names", a("ALERT.SERVICE.CONSOLEPROXY"), "exclude_regex", "(?i)\\b(up in zone|rebooted)\\b", "key_regex", ZONE_RE),
                Resolution.INTERNAL, 3, json("subject_regex", "(?i)\\bup in zone\\b"), true, "Creation failures per zone; the 'up in zone' alert resolves."));
        l.add(rule("Secondary storage VM", 51, "alert", json("names", a("ALERT.SERVICE.SSVM"), "exclude_regex", "(?i)\\b(is up|rebooted)\\b", "key_regex", ZONE_RE),
                Resolution.INTERNAL, 3, json("subject_regex", "(?i)\\bis up\\b"), true, "Creation failures per zone; the 'is up' alert resolves."));
        Rule router = rule("Virtual router health", 60, "alert", json("names", a("ALERT.SERVICE.DOMAINROUTER"), "key_regex", "(?i)(r-\\d+-VM)"), Resolution.INTERNAL, 3, null, false,
                "DISABLED by default: 19,460 alerts in 34 days (health checks, redundancy flaps, site-to-site VPN flaps) and no recovery signal. Enable once a recovery probe exists.");
        router.setEnabled(false);
        l.add(router);
        l.add(rule("Management server", 70, "alert", json("names", a("ALERT.MANAGEMENT"), "key_regex", "(?i)node (\\S+)"), Resolution.INTERNAL, 3, json("subject_regex", "(?i)\\bis up\\b"), true,
                "A node coming up is the recovery of its own down alert."));
        l.add(rule("Usage, sync and HaloPSA plugin alerts", 71, "alert",
                json("names", a("ALERT.TYPE.SYNC", "ALERT.HALOPSA", "ALERT.TYPE.EXTENSION.PATH.NOT.READY"), "name_prefixes", a("ALERT.USAGE"), "key_strip", "^Recovered: "),
                Resolution.INTERNAL, 3, json("subject_regex", "^Recovered: "), true, "The plugin's own type 121 alerts and their 'Recovered:' pair."));
        l.add(rule("Backup validation alert", 80, "alert", json("name_prefixes", a("ALERT.BACKUP.")), Resolution.INTERNAL, 3, null, false, "Backup validation failures. No auto-resolve."));
        l.add(rule("Backup failure event", 81, "event", json("event_types", "(?i)^(VM\\.)?BACKUP", "levels", a("ERROR"), "entity_type", "vm"), Resolution.RESOURCE, 3, null, false,
                "Error-level backup events, ticketed to the VM's client."));
        l.add(rule(PLUGIN_RULE, 998, "plugin", "{}", Resolution.INTERNAL, 3, null, false, "Shape (type, SLA, priority, team) of tickets other HaloPSA lanes raise through TicketLinks, for example orders needing input."));
        l.add(rule(FLOOD_RULE, 999, "plugin", "{}", Resolution.INTERNAL, 3, null, false, "Raised by the plugin when flood control holds signals back (one ticket per hour)."));
        return l;
    }

    public static final String FLOOD_RULE = "Austin Cloud alert flood";
    public static final String PLUGIN_RULE = "Plugin-raised tickets";

    private static Rule rule(String name, int order, String source, String match, Resolution res, int priority, String recovery, boolean autoResolve, String note) {
        return new Rule().setName(name).setPriorityOrder(order).setSource(source).setMatchJson(match).setClientResolution(res).setTicketTypeId(27).setSlaId(3).setPriorityId(priority)
                .setRecoveryJson(recovery).setAutoResolve(autoResolve).setNote(note);
    }
}
