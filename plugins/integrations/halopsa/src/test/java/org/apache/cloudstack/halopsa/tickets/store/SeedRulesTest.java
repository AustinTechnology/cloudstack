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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.cloudstack.halopsa.tickets.engine.Keys;
import org.apache.cloudstack.halopsa.tickets.engine.RuleEngine;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The seed rules compile and classify the alert shapes seen in production (fixture: redacted samples of the 29 Nov 2026 listAlerts). */
public class SeedRulesTest {
    private static List<Rule> rules() {
        List<Rule> out = new ArrayList<>();
        long id = 1;
        for (Rule r : SeedRules.rules()) {
            r.setId(id).setUuid(String.format("%08d-0000", id++));
            out.add(r.compile());
        }
        out.sort((a, b) -> Integer.compare(a.getPriorityOrder(), b.getPriorityOrder()));
        return out;
    }

    private static Signal sig(String name, String subject) {
        return new Signal("alert", "1", name, subject, subject, Instant.now());
    }

    private static String ruleFor(List<Rule> rules, String name, String subject) {
        Optional<Rule> r = RuleEngine.firstMatch(rules, sig(name, subject));
        return r.map(Rule::getName).orElse(null);
    }

    @Test
    public void everySeedRuleCompilesAndTheFloodRuleExists() {
        List<Rule> rules = rules();
        assertEquals(15, rules.size());
        boolean flood = false;
        boolean plugin = false;
        for (Rule r : rules) {
            flood |= SeedRules.FLOOD_RULE.equals(r.getName());
            plugin |= SeedRules.PLUGIN_RULE.equals(r.getName());
        }
        assertTrue(flood && plugin);
    }

    @Test
    public void productionAlertShapesLandOnTheRightRule() throws Exception {
        List<Rule> rules = rules();
        try (InputStream in = getClass().getResourceAsStream("/halopsa/fixtures/tickets/alerts_sample.json")) {
            JsonNode all = new ObjectMapper().readTree(in);
            assertEquals(20, all.size());
            String[] expected = {"VM unable to restart / deploy failure", "VM unable to restart / deploy failure", "Site connection down or issue", "Site connection down or issue",
                "Host down, disconnected or HA action", "Host down, disconnected or HA action", "Primary storage low", "Console proxy VM", "Console proxy VM", null, "Secondary storage VM",
                "Secondary storage VM", null, null, null, "Usage, sync and HaloPSA plugin alerts", "Usage, sync and HaloPSA plugin alerts", "Usage, sync and HaloPSA plugin alerts", null,
                "Usage, sync and HaloPSA plugin alerts"};
            // Not ticketed: a rebooted proxy, the disabled router rules, an upload failure. A management node coming up matches its own rule only as a recovery.
            String[] names = new String[20];
            int i = 0;
            for (JsonNode n : all) {
                names[i] = ruleFor(rules, n.get("name").asText(), n.get("description").asText());
                i++;
            }
            for (int k = 0; k < 20; k++) {
                if (expected[k] == null && names[k] != null && !names[k].equals("Management server")) {
                    throw new AssertionError("alert #" + k + " should not match, matched " + names[k]);
                }
                if (expected[k] != null) {
                    assertEquals("alert #" + k, expected[k], names[k]);
                }
            }
        }
    }

    @Test
    public void routerAndUploadNoiseIsNotTicketed() {
        List<Rule> rules = rules();
        assertEquals(null, ruleFor(rules, "ALERT.SERVICE.DOMAINROUTER", "Health checks failed: 2 failing checks on router r-1-VM / x"));
        assertEquals(null, ruleFor(rules, "ALERT.UPLOAD.FAILED", "Failed to register template"));
        assertEquals(null, ruleFor(rules, "ALERT.SERVICE.CONSOLEPROXY", "Console proxy is rebooted in zone [Z], proxy [v-1-VM]"));
        assertEquals("Host storage pool attach failure", ruleFor(rules, "ALERT.COMPUTE.HOST", "Unable to attach storage pool StoragePool {\"id\":52} on host name: p3-hv01 (id:7)"));
        assertEquals(null, ruleFor(rules, "ALERT.COMPUTE.HOST", "Migration Complete for host name: p1-hv01 (id:4), availability zone: Z"));
    }

    @Test
    public void aSiteConnectionDownAndItsRestoredAlertShareAKey() {
        List<Rule> rules = rules();
        Signal down = sig("ALERT.SITE.CONNECTION", "Site connection down: Site A - NBN: 1 EXAMPLE ST - AVC1");
        Signal issue = sig("ALERT.SITE.CONNECTION", "Site connection issue: Site A - NBN: 1 EXAMPLE ST - AVC1");
        Signal up = sig("ALERT.SITE.CONNECTION", "Site connection restored: Site A - NBN: 1 EXAMPLE ST - AVC1");
        Rule r = RuleEngine.firstMatch(rules, down).get();
        assertEquals(Keys.dedupeKey(r, down), Keys.dedupeKey(r, up));
        assertEquals(Keys.dedupeKey(r, down), Keys.dedupeKey(r, issue));
        assertTrue(r.isRecoverySignal(up));
        assertFalse(r.isRecoverySignal(down));
    }

    @Test
    public void consoleProxyFailureAndUpShareAKeyPerZone() {
        List<Rule> rules = rules();
        Signal fail = sig("ALERT.SERVICE.CONSOLEPROXY", "Console proxy creation failure. Zone [Western Australia - P2]. Error details: null");
        Signal up = sig("ALERT.SERVICE.CONSOLEPROXY", "Console proxy up in zone [Western Australia - P2], proxy [v-416-VM], public IP [x], private IP [y].");
        Signal other = sig("ALERT.SERVICE.CONSOLEPROXY", "Console proxy creation failure. Zone [Western Australia]. Error details: null");
        Rule r = RuleEngine.firstMatch(rules, fail).get();
        assertEquals(Keys.dedupeKey(r, fail), Keys.dedupeKey(r, up));
        assertFalse(Keys.dedupeKey(r, fail).equals(Keys.dedupeKey(r, other)));
    }

    @Test
    public void haloPsaAlertAndItsRecoveredPairShareAKey() {
        List<Rule> rules = rules();
        Signal f = sig("ALERT.HALOPSA", "HaloPSA stream failing: halo.tickets.open");
        Signal ok = sig("ALERT.HALOPSA", "Recovered: HaloPSA stream failing: halo.tickets.open");
        Rule r = RuleEngine.firstMatch(rules, f).get();
        assertEquals(Keys.dedupeKey(r, f), Keys.dedupeKey(r, ok));
        assertTrue(r.isRecoverySignal(ok));
    }

    @Test
    public void entityRegexesExtractTheVmAndHost() {
        List<Rule> rules = rules();
        Rule vm = RuleEngine.firstMatch(rules, sig("ALERT.USERVM", "Unable to restart vm-a which was running on host x")).get();
        java.util.regex.Matcher m = vm.getEntityRegex().matcher("Unable to restart vm-a which was running on host x");
        assertTrue(m.find());
        assertEquals("vm-a", m.group(1));
        m = vm.getEntityRegex().matcher("Failed to deploy Instance [ID: 1a311623-fbcb-4001-b7e4-a21902fe8279]");
        assertTrue(m.find());
        assertEquals("1a311623-fbcb-4001-b7e4-a21902fe8279", m.group(1));
        Rule host = RuleEngine.firstMatch(rules, sig("ALERT.COMPUTE.HOST", "Host in ALERT state")).get();
        String text = "Host in ALERT state, Host {\"id\":19,\"name\":\"p2-hv05\",\"type\":\"Routing\",\"uuid\":\"e9b2af8e-33aa-4664-88c4-d4f272069c4d\"}";
        m = host.getEntityRegex().matcher(text);
        assertTrue(m.find());
        assertEquals("e9b2af8e-33aa-4664-88c4-d4f272069c4d", m.group(1));
        m = host.getEntityRegex().matcher("Host disconnected, name: p1-hv01 (id:f3b2a27b-0a63-4c7e-8e96-345a1847c851), availability zone");
        assertTrue(m.find());
        assertEquals("f3b2a27b-0a63-4c7e-8e96-345a1847c851", m.group(1));
    }

    @Test
    public void aBadRuleDocumentIsRejectedWhenSaved() {
        for (String bad : new String[] {"not json", "[]", "{\"subject_regex\":\"(\"}"}) {
            try {
                new Rule().setMatchJson(bad).compile();
                throw new AssertionError("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
        try {
            new Rule().setRecoveryJson("{\"probe\":\"nope\"}").compile();
            throw new AssertionError("accepted a bad probe");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
