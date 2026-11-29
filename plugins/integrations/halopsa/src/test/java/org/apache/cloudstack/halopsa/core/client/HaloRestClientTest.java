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
package org.apache.cloudstack.halopsa.core.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloAmbiguousException;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Client behaviour against a local stand-in for Halo, serving shapes taken from the redacted P0 fixtures. */
public class HaloRestClientTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private HaloConnection conn;
    private final AtomicInteger tokenCalls = new AtomicInteger();
    private final AtomicInteger apiCalls = new AtomicInteger();
    private final AtomicInteger posts = new AtomicInteger();
    private final List<String> authHeaders = Collections.synchronizedList(new ArrayList<>());
    private volatile Function<HttpExchange, int[]> handler; // returns {status}; handler writes the body itself
    private volatile boolean tokenOk = true;
    private final List<Long> sleeps = new ArrayList<>();
    private volatile boolean live = true;
    private HaloTokenCache tokens;

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/auth/token", ex -> {
            int n = tokenCalls.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            if (!tokenOk) {
                reply(ex, 401, "{}");
                return;
            }
            reply(ex, 200, "{\"access_token\":\"tok" + n + "\",\"expires_in\":3600,\"token_type\":\"Bearer\"}");
        });
        server.createContext("/api/", ex -> {
            apiCalls.incrementAndGet();
            authHeaders.add(ex.getRequestHeaders().getFirst("Authorization"));
            if ("POST".equals(ex.getRequestMethod())) {
                posts.incrementAndGet();
            }
            int[] st = handler.apply(ex);
            if (st != null) {
                ex.close();
            }
        });
        server.start();
        conn = new HaloConnection("http://127.0.0.1:" + server.getAddress().getPort(), null, "AustinTechnology", "app", "s3cret", "all");
        tokens = new HaloTokenCache();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
        if (b.length > 0) {
            ex.getResponseBody().write(b);
        }
        ex.close();
    }

    private HaloRestClient client() {
        CallBudget budget = new CallBudget(() -> 100000, 1000, System::currentTimeMillis, ms -> { });
        return new HaloRestClient(() -> conn, tokens, budget, () -> 5, () -> live, null, sleeps::add);
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = HaloRestClientTest.class.getResourceAsStream("/halopsa/fixtures/core/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void tokenIsCachedAndSharedByKey() throws Exception {
        handler = ex -> {
            try {
                reply(ex, 200, "{\"ok\":true}");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        HaloRestClient c = client();
        for (int i = 0; i < 5; i++) {
            assertTrue(c.get("Client/1", null, CallClass.POLL).get("ok").asBoolean());
        }
        assertEquals(1, tokenCalls.get());
        // an unsaved provider with the same url, tenant, id and secret shares the token; another secret does not
        HaloConnection same = new HaloConnection(conn.getBaseUrl(), null, "AustinTechnology", "app", "s3cret", "all");
        assertEquals(conn.tokenKey(), same.tokenKey());
        c.getWith(same, "Client/1", null, CallClass.INTERACTIVE);
        assertEquals(1, tokenCalls.get());
        HaloConnection other = new HaloConnection(conn.getBaseUrl(), null, "AustinTechnology", "app", "different", "all");
        c.getWith(other, "Client/1", null, CallClass.INTERACTIVE);
        assertEquals(2, tokenCalls.get());
        assertFalse(conn.tokenKey().contains("s3cret"));
    }

    @Test
    public void pagesWithThePagingTripleAndStopsOnShortPage() throws Exception {
        JsonNode fx = MAPPER.readTree(fixture("clients_page.json"));
        JsonNode row = fx.get("clients").get(0);
        List<String> queries = Collections.synchronizedList(new ArrayList<>());
        handler = ex -> {
            try {
                queries.add(ex.getRequestURI().getQuery());
                Map<String, String> q = query(ex);
                int pageNo = Integer.parseInt(q.get("page_no"));
                int size = Integer.parseInt(q.get("page_size"));
                int total = 250;
                StringBuilder b = new StringBuilder("{\"page_no\":" + pageNo + ",\"page_size\":" + size + ",\"record_count\":" + total + ",\"clients\":[");
                int from = (pageNo - 1) * size;
                int to = Math.min(total, from + size);
                for (int i = from; i < to; i++) {
                    b.append(i > from ? "," : "").append(((com.fasterxml.jackson.databind.node.ObjectNode) row.deepCopy()).put("id", i + 1).toString());
                }
                reply(ex, 200, b.append("]}").toString());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        PagedResult r = client().page("Client", null, "clients", 0, CallClass.POLL);
        assertEquals(250, r.getRows().size());
        assertEquals(250, r.getRecordCount());
        assertFalse(r.isIncomplete());
        assertEquals(3, queries.size());
        assertTrue(queries.get(0).contains("pageinate=true") && queries.get(0).contains("page_no=1") && queries.get(0).contains("page_size=100"));
        assertEquals(50, HaloRestClient.defaultPageSize("Asset", null));
        Map<String, String> ri = new LinkedHashMap<>();
        ri.put("includelines", "true");
        assertEquals(10, HaloRestClient.defaultPageSize("RecurringInvoice", ri));
    }

    @Test
    public void aFailedLaterPageIsIncompleteNotAnError() {
        handler = ex -> {
            try {
                Map<String, String> q = query(ex);
                if ("1".equals(q.get("page_no"))) {
                    StringBuilder b = new StringBuilder("{\"record_count\":300,\"clients\":[");
                    for (int i = 0; i < 100; i++) {
                        b.append(i > 0 ? "," : "").append("{\"id\":").append(i + 1).append("}");
                    }
                    reply(ex, 200, b.append("]}").toString());
                } else {
                    reply(ex, 500, "boom");
                }
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        PagedResult r = client().page("Client", null, "clients", 100, CallClass.POLL);
        assertEquals(100, r.getRows().size());
        assertTrue(r.isIncomplete());
        // page 2 was tried 3 times (GET: up to 2 retries), page 1 once
        assertEquals(4, apiCalls.get());
    }

    @Test
    public void a401DropsTheTokenAndReplaysOnce() {
        AtomicInteger n = new AtomicInteger();
        handler = ex -> {
            try {
                if (n.incrementAndGet() == 1) {
                    reply(ex, 401, "{}");
                } else {
                    reply(ex, 200, "{\"id\":7}");
                }
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        JsonNode r = client().get("Client/7", null, CallClass.POLL);
        assertEquals(7, r.get("id").asInt());
        assertEquals(2, tokenCalls.get());
        assertEquals("Bearer tok1", authHeaders.get(0));
        assertEquals("Bearer tok2", authHeaders.get(1));
    }

    @Test
    public void aPersistent401IsNotReplayedForever() {
        handler = ex -> {
            try {
                reply(ex, 401, "{}");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        try {
            client().get("Client/7", null, CallClass.POLL);
            fail();
        } catch (HaloApiException e) {
            assertEquals(401, e.getStatus());
        }
        assertEquals(2, apiCalls.get());
    }

    @Test
    public void a429IsRetriedWithBackoffThenSucceeds() {
        AtomicInteger n = new AtomicInteger();
        handler = ex -> {
            try {
                if (n.incrementAndGet() <= 2) {
                    reply(ex, 429, "{}");
                } else {
                    reply(ex, 200, "{\"ok\":1}");
                }
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        assertNotNull(client().get("Client", null, CallClass.POLL));
        assertEquals(3, apiCalls.get());
        assertEquals(2, sleeps.size());
        assertTrue(sleeps.get(0) >= 2000 && sleeps.get(0) <= 2500);
        assertTrue(sleeps.get(1) >= 4000 && sleeps.get(1) <= 5000);
    }

    @Test
    public void a429IsGivenUpAfterThreeRetries() {
        handler = ex -> {
            try {
                reply(ex, 429, "{}");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        try {
            client().get("Client", null, CallClass.POLL);
            fail();
        } catch (HaloApiException e) {
            assertEquals(429, e.getStatus());
        }
        assertEquals(4, apiCalls.get());
    }

    @Test
    public void aPostIsNeverRetriedAfter5xx() {
        handler = ex -> {
            try {
                ex.getRequestBody().readAllBytes();
                reply(ex, 500, "oops");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        try {
            client().send("POST", "Tickets", "[{\"summary\":\"x\"}]", CallClass.WRITE);
            fail();
        } catch (HaloAmbiguousException e) {
            assertEquals(500, e.getStatus());
        }
        assertEquals(1, posts.get());
    }

    @Test
    public void getRetriesTwiceOn5xx() {
        handler = ex -> {
            try {
                reply(ex, 503, "down");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        try {
            client().get("Client", null, CallClass.POLL);
            fail();
        } catch (HaloApiException e) {
            assertEquals(503, e.getStatus());
        }
        assertEquals(3, apiCalls.get());
    }

    @Test
    public void writesAreBlockedUnlessWriteModeIsLive() {
        live = false;
        handler = ex -> null;
        try {
            client().send("POST", "Tickets", "[]", CallClass.WRITE);
            fail();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("not live"));
        }
        assertEquals(0, apiCalls.get());
        assertEquals(0, tokenCalls.get());
    }

    @Test
    public void a404IsNullAndSecretsAreNotInMessages() {
        handler = ex -> {
            try {
                reply(ex, 404, "");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return null;
        };
        assertNull(client().get("Client/99999", null, CallClass.POLL));
        tokenOk = false;
        tokens = new HaloTokenCache();
        try {
            client().get("Client/1", null, CallClass.POLL);
            fail();
        } catch (HaloApiException e) {
            assertFalse(e.getMessage().contains("s3cret"));
        }
    }

    @Test
    public void notConfiguredIsReportedClearly() {
        conn = null;
        HaloRestClient c = client();
        assertFalse(c.isConfigured());
        try {
            c.get("Client", null, CallClass.POLL);
            fail();
        } catch (HaloApiException e) {
            assertTrue(e.getMessage().contains("No enabled HaloPSA provider"));
        }
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> m = new LinkedHashMap<>();
        String q = ex.getRequestURI().getRawQuery();
        if (q != null) {
            for (String kv : q.split("&")) {
                String[] p = kv.split("=", 2);
                m.put(p[0], p.length > 1 ? p[1] : "");
            }
        }
        return m;
    }
}
