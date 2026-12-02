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
package org.apache.cloudstack.licensing.directory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

/** The Graph client against recorded/synthetic responses (the live Austin Graph app does not exist yet): request shape, token cache, error classes, no leaks. */
public class GraphClientTest {
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String GROUP = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String SECRET = "SYNTHETIC-SECRET-VALUE";

    /** Serves queued fixtures in order and records every request. */
    private static final class FakeHttp implements GraphHttp {
        final Deque<Object> queue = new ArrayDeque<>();
        final List<String> methods = new ArrayList<>();
        final List<String> urls = new ArrayList<>();
        final List<Map<String, String>> headers = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();

        FakeHttp reply(int status, String fixture) {
            queue.add(new Response(status, fixture(fixture)));
            return this;
        }

        FakeHttp fail(IOException e) {
            queue.add(e);
            return this;
        }

        @Override
        public Response send(String method, String url, Map<String, String> h, String body) throws IOException {
            methods.add(method);
            urls.add(url);
            headers.add(h);
            bodies.add(body);
            Object next = queue.poll();
            if (next instanceof IOException) {
                throw (IOException) next;
            }
            if (next == null) {
                throw new AssertionError("unexpected request " + method + " " + url);
            }
            return (Response) next;
        }
    }

    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private FakeHttp http;
    private MutableClock clock;
    private GraphClient client;

    static String fixture(String name) {
        try (InputStream in = GraphClientTest.class.getResourceAsStream("graph/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException | NullPointerException e) {
            throw new AssertionError("missing fixture " + name, e);
        }
    }

    @Before
    public void setUp() {
        http = new FakeHttp();
        clock = new MutableClock();
        client = new GraphClient(http, clock);
    }

    private GraphException failure() {
        try {
            client.countEnabledMembers("client-id", SECRET, TENANT, GROUP);
        } catch (GraphException e) {
            return e;
        }
        fail("expected a GraphException");
        return null;
    }

    @Test
    public void countsEnabledMembersWithTheDesignedRequest() {
        http.reply(200, "token-ok.json").reply(200, "graph-count-12.txt");
        assertEquals(12L, client.countEnabledMembers("client-id", SECRET, TENANT, GROUP));

        assertEquals("POST", http.methods.get(0));
        assertEquals("https://login.microsoftonline.com/" + TENANT + "/oauth2/v2.0/token", http.urls.get(0));
        String form = http.bodies.get(0);
        assertTrue(form.contains("grant_type=client_credentials") && form.contains("client_id=client-id") && form.contains("client_secret=" + SECRET));
        assertTrue("scope is the Graph .default", form.contains("scope=https%3A%2F%2Fgraph.microsoft.com%2F.default"));

        assertEquals("GET", http.methods.get(1));
        assertEquals("https://graph.microsoft.com/v1.0/groups/" + GROUP + "/transitiveMembers/microsoft.graph.user/$count"
                + "?%24filter=accountEnabled%20eq%20true%20and%20userType%20eq%20%27Member%27", http.urls.get(1));
        assertEquals("eventual", http.headers.get(1).get("ConsistencyLevel"));
        assertEquals("Bearer SYNTHETIC-TOKEN-ALPHA", http.headers.get(1).get("Authorization"));
    }

    @Test
    public void aByteOrderMarkBeforeTheIntegerIsTolerated() {
        http.reply(200, "token-ok.json").reply(200, "graph-count-bom.txt");
        assertEquals(28L, client.countEnabledMembers("client-id", SECRET, TENANT, GROUP));
    }

    @Test
    public void theTokenIsCachedUntilFiveMinutesBeforeItExpires() {
        http.reply(200, "token-ok-short.json").reply(200, "graph-count-12.txt").reply(200, "graph-count-12.txt").reply(200, "token-ok.json").reply(200, "graph-count-12.txt");
        client.countEnabledMembers("client-id", SECRET, TENANT, GROUP);
        clock.now = clock.now.plus(Duration.ofSeconds(50)); // 400 s token: usable for 100 s
        client.countEnabledMembers("client-id", SECRET, TENANT, GROUP);
        assertEquals("one token request, two counts", 3, http.urls.size());
        clock.now = clock.now.plus(Duration.ofSeconds(60)); // now past 100 s
        client.countEnabledMembers("client-id", SECRET, TENANT, GROUP);
        assertEquals("a fresh token was requested", 5, http.urls.size());
        assertTrue(http.urls.get(3).endsWith("/oauth2/v2.0/token"));
    }

    @Test
    public void aRejectedTokenIsRefreshedOnceThenGivenUp() {
        http.reply(200, "token-ok.json").reply(401, "graph-403.json").reply(200, "token-ok.json").reply(200, "graph-count-12.txt");
        assertEquals(12L, client.countEnabledMembers("client-id", SECRET, TENANT, GROUP));
        assertEquals(4, http.urls.size());
    }

    @Test
    public void graphErrorsKeepOnlyTheStatusAndTheErrorCode() {
        http.reply(200, "token-ok.json").reply(403, "graph-403.json");
        assertEquals("HTTP 403/Authorization_RequestDenied", failure().errorClass());
        http.reply(404, "graph-404.json");
        assertEquals("HTTP 404/Request_ResourceNotFound", failure().errorClass());
        http.reply(429, "graph-429.json");
        assertEquals("HTTP 429/TooManyRequests", failure().errorClass());
        http.reply(503, "graph-count-html.txt");
        assertEquals("a non-JSON body gives the status alone", "HTTP 503", failure().errorClass());
    }

    @Test
    public void tokenErrorsNameTheEntraCodeButNotTheDescription() {
        http.reply(400, "token-err-700016.json");
        assertEquals("token HTTP 400/unauthorized_client AADSTS700016", failure().errorClass());
        http.reply(401, "token-err-invalid-client.json");
        GraphException e = failure();
        assertEquals("token HTTP 401/invalid_client AADSTS7000215", e.errorClass());
        assertFalse(e.errorClass().contains("synthetic-secret-echo"));
    }

    @Test
    public void aNonIntegerCountIsABadResponseNotAZero() {
        http.reply(200, "token-ok.json").reply(200, "graph-count-html.txt");
        assertEquals("bad response", failure().errorClass());
    }

    @Test
    public void aNetworkFailureIsClassifiedByExceptionType() {
        http.fail(new java.net.ConnectException("connect to login.microsoftonline.com refused for " + SECRET));
        assertEquals("network ConnectException", failure().errorClass());
    }

    @Test
    public void noFailureMessageCarriesASecretATokenOrAMemberName() {
        http.reply(200, "token-ok.json").reply(403, "graph-403.json");
        String m = failure().getMessage();
        for (String leak : new String[] {SECRET, "SYNTHETIC-TOKEN", "alice.example", "synthetic.test", "client-id"}) {
            assertFalse(m + " leaks " + leak, m.contains(leak));
        }
    }

    @Test
    public void missingCredentialsAndMalformedIdsNeverReachTheNetwork() {
        for (String[] args : new String[][] {{"", SECRET, TENANT, GROUP}, {"client-id", "", TENANT, GROUP}, {"client-id", SECRET, "contoso.onmicrosoft.com", GROUP},
                {"client-id", SECRET, TENANT, "../users"}, {"client-id", SECRET, TENANT + "/x", GROUP}}) {
            try {
                client.countEnabledMembers(args[0], args[1], args[2], args[3]);
                fail("expected a refusal");
            } catch (GraphException expected) {
                assertTrue(expected.errorClass().length() > 0);
            }
        }
        assertTrue("no request was sent", http.urls.isEmpty());
    }
}
