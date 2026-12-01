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
package org.apache.cloudstack.voice.yeastar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

/** The Yeastar client over the real PSE fixtures (Docs/Voice/fixtures/yeastar, probe of JW-WA-PBX01 on 83.25.0.27). */
public class YeastarSessionTest {
    private static final String BASE = "https://pbx.example.com:8088";

    private static String fixture(String name) {
        try (InputStream in = YeastarSessionTest.class.getResourceAsStream("/yeastar/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    /** Answers by endpoint; records every URL and body. */
    private static class Fake implements YeastarTransport {
        final List<String> urls = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        final java.util.Map<String, java.util.Deque<String>> answers = new java.util.HashMap<>();

        Fake on(String endpoint, String... bodies) {
            java.util.Deque<String> q = answers.computeIfAbsent(endpoint, k -> new java.util.ArrayDeque<>());
            for (String b : bodies) {
                q.addLast(b);
            }
            return this;
        }

        private String answer(String url, String body) throws IOException {
            urls.add(url);
            bodies.add(body);
            String path = url.substring(url.indexOf("/openapi/v1.0/") + "/openapi/v1.0/".length());
            int q = path.indexOf('?');
            String endpoint = q < 0 ? path : path.substring(0, q);
            java.util.Deque<String> d = answers.get(endpoint);
            if (d == null || d.isEmpty()) {
                throw new IOException("HTTP 404");
            }
            return d.size() > 1 ? d.pollFirst() : d.peekFirst();
        }

        @Override
        public String get(String url) throws IOException {
            return answer(url, null);
        }

        @Override
        public String post(String url, String jsonBody) throws IOException {
            return answer(url, jsonBody);
        }

        long count(String endpoint) {
            return urls.stream().filter(u -> u.contains("/openapi/v1.0/" + endpoint + "?") || u.endsWith("/openapi/v1.0/" + endpoint)).count();
        }
    }

    private static final String TOKEN_OK = "{\"errcode\":0,\"errmsg\":\"SUCCESS\",\"access_token\":\"TOK-1\",\"access_token_expire_time\":1800,"
            + "\"refresh_token\":\"R-1\",\"refresh_token_expire_time\":86400}";

    private static YeastarSession session(Fake f, AtomicLong clock) {
        return new YeastarSession(new YeastarConnection(BASE, "client-id", "client-secret", null), f, clock::get, ms -> { });
    }

    @Test
    public void readsParseTheLiveFixtures() {
        Fake f = new Fake().on("get_token", TOKEN_OK).on("system/information", fixture("system_information.json")).on("system/capacity", "{\"errcode\":0,\"errmsg\":\"SUCCESS\",\"data\":{\"extension_capacity\":800,\"extension_used\":5,\"cc_capacity\":8,\"cc_used\":0}}")
                .on("extension/list", fixture("extension_list.json")).on("trunk/list", fixture("trunk_list.json")).on("phone/search", fixture("phone_search.json"));
        YeastarReads r = new YeastarReads(session(f, new AtomicLong(1)));
        assertEquals("83.25.0.27", r.systemInformation().firmware);
        YeastarReads.Capacity c = r.systemCapacity();
        assertEquals(800, c.extensionCapacity);
        assertEquals(5, c.extensionUsed);
        assertEquals("the fixture is the live shape with scrubbed values: 3 rows on the page", 3, r.extensions().size());
        assertFalse(r.extensions().get(0).online);
        assertTrue("data: null is an empty list, not an error", r.trunks().isEmpty());
        assertTrue(r.phones().isEmpty());
        assertEquals("one token serves every call", 1, f.count("get_token"));
        assertTrue(f.urls.get(1).contains("access_token=TOK-1"));
    }

    @Test
    public void extensionOnlineReadsEveryClientsStatusList() {
        // Redacted real shapes (2 Dec 2026): FEC 83.25 SIP phone, NHC 83.25 Linkus mobile, an unregistered extension,
        // a client with only the top-level status, and a listed contact that is not registered.
        Fake f = new Fake().on("get_token", TOKEN_OK).on("extension/list", fixture("extension_list_online.json"));
        List<YeastarReads.Extension> ext = new YeastarReads(session(f, new AtomicLong(1))).extensions();
        assertEquals(5, ext.size());
        assertTrue("FEC: sip_phone.status 0 but status_list [1] is registered", ext.get(0).online);
        assertEquals("192.0.2.11", ext.get(0).sipPhoneIp);
        assertTrue("NHC: linkus_mobile status_list [1]", ext.get(1).online);
        assertNull(ext.get(1).sipPhoneIp);
        assertFalse("no client registered", ext.get(2).online);
        assertTrue("no status_list: fall back to the top-level status", ext.get(3).online);
        assertFalse("status_list present: its entries decide, all 0", ext.get(4).online);
    }

    @Test
    public void getTokenSendsTheCredentialsInTheBodyAndNoTokenInTheUrl() {
        Fake f = new Fake().on("get_token", TOKEN_OK).on("system/information", fixture("system_information.json"));
        new YeastarReads(session(f, new AtomicLong(1))).systemInformation();
        assertEquals(BASE + "/openapi/v1.0/get_token", f.urls.get(0));
        assertTrue(f.bodies.get(0).contains("\"username\":\"client-id\"") && f.bodies.get(0).contains("\"password\":\"client-secret\""));
    }

    @Test
    public void theTokenIsRefreshedAtTwentyFiveMinutesAndReleasedOnClose() {
        AtomicLong clock = new AtomicLong(1_000L);
        Fake f = new Fake().on("get_token", TOKEN_OK).on("system/information", fixture("system_information.json")).on("del_token", "{\"errcode\":0,\"errmsg\":\"SUCCESS\"}");
        YeastarSession s = session(f, clock);
        YeastarReads r = new YeastarReads(s);
        r.systemInformation();
        clock.addAndGet(24L * 60_000L);
        r.systemInformation();
        assertEquals(1, f.count("get_token"));
        clock.addAndGet(2L * 60_000L);
        r.systemInformation();
        assertEquals("a new token after 25 minutes", 2, f.count("get_token"));
        s.close();
        assertEquals(1, f.count("del_token"));
    }

    @Test
    public void anExpiredTokenIsReplacedOnceThenTheCallIsRetried() {
        Fake f = new Fake().on("get_token", TOKEN_OK).on("system/information",
                "{\"errcode\":10004,\"errmsg\":\"TOKEN EXPIRED\"}", fixture("system_information.json"));
        assertEquals("83.25.0.27", new YeastarReads(session(f, new AtomicLong(1))).systemInformation().firmware);
        assertEquals(2, f.count("get_token"));
    }

    @Test
    public void getTokenIsNeverRetriedMoreThanTwiceBecauseFiveFailuresBlockTheIp() {
        Fake f = new Fake().on("get_token", "{\"errcode\":70123,\"errmsg\":\"API UNAVAILABLE\"}");
        YeastarSession s = session(f, new AtomicLong(1));
        for (int i = 0; i < 2; i++) {
            try {
                s.get("system/information", null);
                fail();
            } catch (YeastarException e) {
                assertEquals(70123, e.errcode());
            }
        }
        try {
            s.get("system/information", null);
            fail();
        } catch (YeastarException e) {
            assertTrue(e.getMessage().contains("not retrying"));
        }
        assertEquals("the third attempt never reached the PBX", 2, f.count("get_token"));
        s.reset();
        try {
            s.get("system/information", null);
        } catch (YeastarException expected) {
            assertEquals(3, f.count("get_token"));
        }
    }

    @Test
    public void errorsCarryTheCodeButNeverTheSecret() {
        Fake f = new Fake().on("get_token", "{\"errcode\":70004,\"errmsg\":\"ACCOUNT IP BLOCKED\"}");
        try {
            session(f, new AtomicLong(1)).get("system/information", null);
            fail();
        } catch (YeastarException e) {
            assertEquals(70004, e.errcode());
            assertFalse(e.getMessage().contains("client-secret"));
        }
    }

    @Test
    public void aCertificatePinIsNormalisedAndOtherCertificatesAreRefused() throws Exception {
        assertEquals("abcdef0123", PinnedTls.normalise("AB:CD:EF:01:23"));
        assertEquals(new YeastarConnection(BASE + "/", "a", "b", null).baseUrl, BASE);
        assertFalse(new YeastarConnection(BASE, "a", "b", null).toString().contains("b\""));
        java.security.cert.X509Certificate[] none = new java.security.cert.X509Certificate[0];
        try {
            PinnedTls.manager("aa").checkServerTrusted(none, "RSA");
            fail();
        } catch (java.security.cert.CertificateException expected) {
            assertTrue(expected.getMessage().contains("pinned"));
        }
    }
}
