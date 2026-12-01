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
package org.apache.cloudstack.cephcapacity;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Two fake mgrs: the first is a standby (dashboard 503, Prometheus 200 with an empty body), the second is active. */
public class CephMgrClientTest {
    private HttpServer standby;
    private HttpServer active;
    private String password = "s3cret-canary";

    private static void send(HttpExchange x, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
        if (b.length > 0) {
            try (OutputStream o = x.getResponseBody()) {
                o.write(b);
            }
        }
        x.close();
    }

    @Before
    public void setUp() throws IOException {
        standby = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        standby.createContext("/api", x -> send(x, 503, "{\"detail\": \"Keep on looking\"}"));
        standby.createContext("/metrics", x -> send(x, 200, ""));
        standby.start();
        active = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        active.createContext("/api/auth", x -> {
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean ok = body.contains("\"" + password + "\"") && CephMgrClient.V1.equals(x.getRequestHeaders().getFirst("Accept"));
            send(x, ok ? 201 : 401, ok ? "{\"token\": \"tok\"}" : "{}");
        });
        active.createContext("/api/pool", x -> send(x, "Bearer tok".equals(x.getRequestHeaders().getFirst("Authorization")) ? 200 : 401,
                CephCapacityCalculatorTest.resource("pool.json")));
        active.createContext("/api/erasure_code_profile", x -> send(x, 200, CephCapacityCalculatorTest.resource("ec_profiles.json")));
        active.createContext("/api/crush_rule", x -> {
            boolean v2 = CephMgrClient.V2.equals(x.getRequestHeaders().getFirst("Accept"));
            send(x, v2 ? 200 : 415, v2 ? CephCapacityCalculatorTest.resource("crush_rules.json") : "{}");
        });
        active.createContext("/metrics", x -> send(x, 200, CephCapacityCalculatorTest.resource("metrics-active.txt")));
        active.start();
    }

    @After
    public void tearDown() {
        standby.stop(0);
        active.stop(0);
    }

    private String url(HttpServer s) {
        return "http://127.0.0.1:" + s.getAddress().getPort();
    }

    @Test
    public void failsOverFromStandbyToActiveMgr() throws IOException {
        CephMgrClient c = new CephMgrClient(url(standby) + "/, " + url(active), url(standby) + "," + url(active),
                "cloudstack-ro", password, "", 5000);
        CephSnapshot s = c.fetch();
        Assert.assertEquals(url(active), s.dashboardUrl);
        Assert.assertEquals(url(active), s.prometheusUrl);
        Assert.assertEquals(29, s.pools.size());
        Assert.assertEquals(3, s.classTotals.size());
        Assert.assertEquals("ssd", s.classOf(s.pools.get("rbd.p3.ssd.ec22")));
        Assert.assertNotNull(s.getCollected());
    }

    @Test
    public void errorsNeverCarryThePassword() {
        CephMgrClient c = new CephMgrClient(url(standby) + "," + url(active), url(active), "cloudstack-ro", "wrong-" + password, "", 5000);
        try {
            c.fetch();
            Assert.fail("expected failure");
        } catch (IOException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("auth answered HTTP 401"));
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("auth answered HTTP 503"));
            Assert.assertFalse(e.getMessage(), e.getMessage().contains(password));
        }
    }

    @Test
    public void noActivePrometheusIsAnError() {
        CephMgrClient c = new CephMgrClient(url(active), url(standby), "cloudstack-ro", password, "", 5000);
        try {
            c.fetch();
            Assert.fail("expected failure");
        } catch (IOException e) {
            Assert.assertTrue(e.getMessage(), e.getMessage().contains("standby"));
        }
    }
}
