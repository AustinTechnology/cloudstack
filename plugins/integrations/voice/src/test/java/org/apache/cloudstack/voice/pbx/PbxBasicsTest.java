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
package org.apache.cloudstack.voice.pbx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.apache.cloudstack.voice.yeastar.YeastarConnection;
import org.apache.cloudstack.voice.yeastar.YeastarSession;
import org.apache.cloudstack.voice.yeastar.YeastarTransport;
import org.junit.Test;

/** The Yeastar request bodies, the admin password policy and the wizard's input rules. */
public class PbxBasicsTest {
    private static String fixture(String name) {
        try (InputStream in = PbxBasicsTest.class.getResourceAsStream("/yeastar/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static class Fake implements YeastarTransport {
        final List<String> urls = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        final Map<String, Deque<String>> answers = new HashMap<>();

        Fake on(String endpoint, String body) {
            answers.computeIfAbsent(endpoint, k -> new ArrayDeque<>()).add(body);
            return this;
        }

        private String answer(String url, String body) {
            urls.add(url);
            bodies.add(body);
            String path = url.substring(url.indexOf("/openapi/v1.0/") + 14);
            path = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;
            Deque<String> q = answers.get(path);
            if (q == null) {
                fail("unexpected call " + path);
            }
            return q.size() > 1 ? q.poll() : q.peek();
        }

        @Override
        public String get(String url) {
            return answer(url, null);
        }

        @Override
        public String post(String url, String jsonBody) {
            return answer(url, jsonBody);
        }
    }

    private YeastarPseApi api(Fake f) {
        f.on("get_token", "{\"errcode\":0,\"errmsg\":\"SUCCESS\",\"access_token\":\"tok\",\"access_token_expire_time\":1800}");
        long[] now = {0};
        YeastarSession s = new YeastarSession(new YeastarConnection("https://pbx.example.com:8088", "id", "secret", null), f, () -> now[0] += 1000, ms -> { });
        return new YeastarPseApi(s);
    }

    @Test
    public void routeListsReadTheLiveShapeAndAnEmptyListIsNull() {
        Fake f = new Fake().on("inbound_route/list", fixture("inbound_route_list.json")).on("outbound_route/list", fixture("outbound_route_list.json"));
        YeastarPseApi api = api(f);
        assertEquals(1, api.inboundRoutes().size());
        assertEquals("<str>", api.inboundRoutes().get(0).name);
        assertEquals(1, api.outboundRoutes().size());
        Fake empty = new Fake().on("outbound_route/list", "{\"errcode\":0,\"errmsg\":\"SUCCESS\",\"total_number\":0,\"data\":null}");
        assertTrue("an empty list comes back as null data", api(empty).outboundRoutes().isEmpty());
    }

    @Test
    public void createCallsCarryTheDocumentedFields() throws IOException {
        Fake f = new Fake().on("trunk/create", "{\"errcode\":0,\"id\":19}").on("extension/create", "{\"errcode\":0,\"id\":20}")
                .on("inbound_route/create", "{\"errcode\":0,\"id\":21}").on("outbound_route/create", "{\"errcode\":0,\"id\":22}");
        YeastarPseApi api = api(f);
        assertEquals(19, api.createRegisterTrunk("NetSIP 76778", "sip.netsip.net.au", 5060, "76778", "pw", "76778", "ulaw,alaw"));
        assertEquals(20, api.createExtension("101", "Front", "Desk", "f@x.example", "Aa1bcdefghijkmnp", "Bb2cdefghijkmnpq"));
        assertEquals(21, api.createInboundRoute("CloudStack DIDs", 19, java.util.Arrays.asList("61862884915"), 20));
        assertEquals(22, api.createOutboundRoute("CloudStack outbound", 19, java.util.Arrays.asList(20L)));
        com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.JsonNode trunk = m.readTree(f.bodies.get(1));
        assertEquals("register", trunk.get("type").asText());
        assertEquals("general", trunk.get("country").asText());
        assertEquals("sip.netsip.net.au", trunk.get("hostname").asText());
        assertEquals(5060, trunk.get("port").asInt());
        assertEquals("76778", trunk.get("auth_name").asText());
        com.fasterxml.jackson.databind.JsonNode ext = m.readTree(f.bodies.get(2));
        assertEquals("SIP", ext.get("type").asText());
        assertEquals("101", ext.get("reg_name").asText());
        assertEquals(1, ext.get("concurrent_registrations").asInt());
        assertEquals("available", ext.get("presence_status").asText());
        com.fasterxml.jackson.databind.JsonNode in = m.readTree(f.bodies.get(3));
        assertEquals("61862884915", in.get("did_pattern_list").get(0).get("did_pattern").asText());
        assertEquals(19, in.get("trunk_list").get(0).get("id").asInt());
        assertEquals("extension", in.get("def_dest").asText());
        assertEquals("20", in.get("def_dest_value").asText());
        com.fasterxml.jackson.databind.JsonNode out = m.readTree(f.bodies.get(4));
        assertEquals("X.", out.get("dial_pattern_list").get(0).get("pattern").asText());
        assertEquals("disable", out.get("pin_protect").asText());
        assertEquals("extension", out.get("ext_list").get(0).get("type").asText());
    }

    @Test
    public void adminPasswordsFollowTheStandardAndTheYeastarRule() {
        Random rnd = new Random(7);
        for (int i = 0; i < 2000; i++) {
            String p = AdminPassword.generate(rnd);
            String[] words = p.split("-");
            assertEquals(p, 4, words.length);
            int capitals = 0;
            int digits = 0;
            for (String w : words) {
                if (Character.isUpperCase(w.charAt(0))) {
                    capitals++;
                }
                digits += w.replaceAll("[^0-9]", "").length();
            }
            assertTrue(p, capitals >= 1 && capitals <= 4);
            assertEquals(p, 1, digits);
            assertTrue(p, p.matches("(?=.*[A-Z])(?=.*[a-z])(?=.*\\d).{10,}"));
        }
        assertFalse(AdminPassword.generate().equals(AdminPassword.generate()));
        String secret = AdminPassword.randomSecret();
        assertEquals(16, secret.length());
        assertTrue(secret.matches("(?=.*[A-Z])(?=.*[a-z])(?=.*\\d)[A-Za-z0-9]+"));
    }

    @Test
    public void theWizardInputIsNormalisedAndChecked() {
        PbxSpec s = PbxSpec.parse("{\"adminEmail\":\"a@b.example\",\"extensions\":[{\"number\":\"101\",\"name\":\" Front Desk \",\"email\":\"f@b.example\"}],"
                + "\"dids\":[\"(08) 6288 4915\",\"+61 8 6288 4915\",\"61862884916\"],\"offeringId\":\"o-1\"}").validated();
        assertEquals(java.util.Arrays.asList("61862884915", "61862884916"), s.dids);
        assertEquals("101", s.defaultExtension);
        assertEquals("Front Desk", s.extensions.get(0).name);
        assertEquals(s.toJson(), PbxSpec.parse(s.toJson()).validated().toJson());
        for (String bad : new String[] {"{\"extensions\":[{\"number\":\"1\",\"name\":\"x\"}]}", "{\"extensions\":[{\"number\":\"101\",\"name\":\"x\"},{\"number\":\"101\",\"name\":\"y\"}]}",
            "{\"dids\":[\"0862884915\"]}", "{\"dids\":[\"hello\"]}", "{\"extensions\":[{\"number\":\"101\",\"name\":\"x\"}],\"defaultExtension\":\"999\"}",
            "{\"adminEmail\":\"not-an-email\"}"}) {
            try {
                PbxSpec.parse(bad).validated();
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
        }
        PbxSpec stored = PbxSpec.parse("{\"extensions\":[{\"number\":\"101\",\"name\":\"Old\"}],\"dids\":[\"61862884915\"]}");
        PbxSpec more = PbxSpec.parse("{\"extensions\":[{\"number\":\"101\",\"name\":\"New\"},{\"number\":\"102\",\"name\":\"Two\"}],\"dids\":[\"61862884916\"]}");
        PbxSpec merged = stored.merge(more);
        assertEquals(2, merged.extensions.size());
        assertEquals("New", merged.extensions.get(0).name);
        assertEquals(2, merged.dids.size());
    }
}
