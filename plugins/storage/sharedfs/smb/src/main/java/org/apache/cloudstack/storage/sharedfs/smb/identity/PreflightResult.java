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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * What the gateway found when it looked at the customer's domain controllers (DESIGN 6.1 step 2). The agent prints
 * {@code {"checks":[{"name","target","ok","detail"}]}}; the plain-English fix for a failed check is added here, so the wording is in one place.
 * Check names: {@code dns.srv}, {@code tcp.<port>} (target = a DC), {@code time.skew}, {@code ldap.ping}, {@code join.secure_channel}.
 */
public final class PreflightResult {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** One check. */
    public static final class Check {
        public final String name;
        public final String target;
        public final boolean ok;
        public final String detail;
        public final String fix;

        Check(String name, String target, boolean ok, String detail, String fix) {
            this.name = name;
            this.target = target;
            this.ok = ok;
            this.detail = detail;
            this.fix = fix;
        }
    }

    public final List<Check> checks;

    private PreflightResult(List<Check> checks) {
        this.checks = checks;
    }

    /** Parses the agent's output; {@code gateway} (nullable) is the gateway's address for the firewall hints. Throws when there is no usable result. */
    public static PreflightResult parse(String json, String realm, String gateway) {
        List<Check> out = new ArrayList<>();
        try {
            JsonNode arr = MAPPER.readTree(json == null ? "" : json).path("checks");
            if (arr.isArray()) {
                for (JsonNode n : arr) {
                    String name = n.path("name").asText("");
                    if (name.isEmpty()) {
                        continue;
                    }
                    boolean ok = n.path("ok").asBoolean(false);
                    String target = n.path("target").isMissingNode() || n.path("target").isNull() ? null : n.path("target").asText();
                    String detail = StringUtils.abbreviate(StringUtils.defaultString(n.path("detail").asText(null)), 300);
                    out.add(new Check(name, target, ok, detail, ok ? null : fixFor(name, target, realm, gateway)));
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            throw new IllegalStateException("The file server returned no readable directory test result");
        }
        if (out.isEmpty()) {
            throw new IllegalStateException("The file server returned no readable directory test result");
        }
        return new PreflightResult(out);
    }

    static String fixFor(String name, String target, String realm, String gateway) {
        String from = StringUtils.isBlank(gateway) ? "the file server's network" : gateway;
        if ("dns.srv".equals(name)) {
            return "Make sure the DNS servers set on this file server answer for " + realm + " (the record _ldap._tcp.dc._msdcs." + realm + ") and are reachable over the VPN";
        }
        if (name.startsWith("tcp.")) {
            return "Open TCP " + name.substring(4) + " from " + from + " to " + StringUtils.defaultString(target, "the domain controller") + " over the VPN";
        }
        if ("time.skew".equals(name)) {
            return "The clock differs from the domain controller by 5 minutes or more: fix the time on the domain controller or allow UDP 123 from " + from;
        }
        if ("ldap.ping".equals(name)) {
            return "The domain controller " + StringUtils.defaultString(target, "") + " does not answer an LDAP query: check TCP 389 and that the Active Directory Domain Services role is running";
        }
        if ("join.secure_channel".equals(name)) {
            return "The trust between this file server and the domain is broken: leave the domain and join it again";
        }
        return "Check the connection to the domain controllers";
    }

    public boolean passed() {
        return checks.stream().allMatch(c -> c.ok);
    }

    /** One line for History and error texts. */
    public String summary() {
        List<String> failed = new ArrayList<>();
        for (Check c : checks) {
            if (!c.ok) {
                failed.add(c.name + (c.target == null ? "" : " " + c.target) + (StringUtils.isBlank(c.detail) ? "" : " (" + c.detail + ")"));
            }
        }
        if (failed.isEmpty()) {
            return "all " + checks.size() + " checks passed";
        }
        return failed.size() + " of " + checks.size() + " checks failed: " + StringUtils.abbreviate(String.join("; ", failed), 600);
    }

    /**
     * The directory state the checks imply for a joined server: a domain controller is usable when its Kerberos (88) and LDAP (389) ports
     * answer; none usable is {@code unreachable}, some is {@code degraded}, all is {@code joined}. Null when the checks carry no per-controller port result.
     */
    public String stateForJoined(List<String> controllers) {
        Map<String, boolean[]> perDc = new LinkedHashMap<>();
        for (String dc : controllers) {
            perDc.put(dc, new boolean[] {false, false});
        }
        boolean seen = false;
        for (Check c : checks) {
            boolean[] f = c.target == null ? null : perDc.get(c.target);
            if (f != null && ("tcp.88".equals(c.name) || "tcp.389".equals(c.name))) {
                seen = true;
                f[c.name.equals("tcp.88") ? 0 : 1] = c.ok;
            }
        }
        if (!seen) {
            return null;
        }
        int usable = 0;
        for (boolean[] f : perDc.values()) {
            if (f[0] && f[1]) {
                usable++;
            }
        }
        boolean channelOk = checks.stream().noneMatch(c -> "join.secure_channel".equals(c.name) && !c.ok);
        if (usable == 0) {
            return "unreachable";
        }
        return usable < perDc.size() || !channelOk ? "degraded" : "joined";
    }
}
