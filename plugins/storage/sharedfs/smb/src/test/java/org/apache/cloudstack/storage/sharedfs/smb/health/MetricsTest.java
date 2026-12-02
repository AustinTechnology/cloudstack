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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.junit.Test;

public class MetricsTest {
    private static HealthTarget server(String health, String state) {
        HealthTarget t = new HealthTarget();
        t.id = 1;
        t.uuid = "u-1";
        t.name = "fi\"les";
        t.domainName = "ACME";
        t.vmId = 9L;
        t.sharedFsState = state;
        t.health = health;
        t.directoryState = "joined";
        t.capacityBytes = 1000L;
        t.usedBytes = 250L;
        t.lastSeen = Instant.ofEpochSecond(1_700_000_000L);
        t.lastStatusJson = "{\"smb_sessions\":7}";
        return t;
    }

    @Test
    public void rendersTheDesignedGaugesWithEscapedLabels() {
        String text = MetricsRenderer.render(List.of(server("ok", "Ready")), List.of(new HealthContributor() {
            @Override
            public List<Gauge> gauges(HealthTarget t) {
                return List.of(new Gauge("fileshares_share_used_bytes", 42, "share", "s-1"));
            }
        }));
        assertTrue(text, text.contains("# TYPE fileshares_up gauge\nfileshares_up{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\"} 1\n"));
        assertTrue(text, text.contains("fileshares_directory_state{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\",state=\"joined\"} 1\n"));
        assertTrue(text, text.contains("state=\"unreachable\"} 0\n"));
        assertTrue(text, text.contains("fileshares_capacity_bytes{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\"} 1000\n"));
        assertTrue(text, text.contains("fileshares_used_bytes{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\"} 250\n"));
        assertTrue(text, text.contains("fileshares_last_seen_timestamp_seconds{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\"} 1700000000\n"));
        assertTrue(text, text.contains("fileshares_smb_sessions{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\"} 7\n"));
        assertTrue(text, text.contains("fileshares_share_used_bytes{server=\"u-1\",name=\"fi\\\"les\",domain=\"ACME\",share=\"s-1\"} 42\n"));
        assertEquals("one TYPE line per metric", 1, text.split("# TYPE fileshares_up gauge", -1).length - 1);
    }

    @Test
    public void upIsZeroWhenDownAndAbsentWhenUnknownOrStopped() {
        assertTrue(MetricsRenderer.render(List.of(server("down", "Ready")), List.of()).contains("} 0\n"));
        assertFalse(MetricsRenderer.render(List.of(server("unknown", "Ready")), List.of()).contains("fileshares_up"));
        assertFalse(MetricsRenderer.render(List.of(server("ok", "Stopped")), List.of()).contains("fileshares_up"));
        assertEquals("", MetricsRenderer.render(List.of(), List.of()));
    }

    @Test
    public void sessionsComeFromTheStatusJsonOnlyWhenNumeric() {
        assertNull(MetricsRenderer.smbSessions(null));
        assertNull(MetricsRenderer.smbSessions("not json"));
        assertNull(MetricsRenderer.smbSessions("{\"smb_sessions\":\"x\"}"));
        assertEquals(3.0, MetricsRenderer.smbSessions("{\"smb_sessions\":3}"), 0);
    }

    @Test
    public void allowlistTakesLiteralAddressesAndCidrsAndNeverNames() throws Exception {
        InetAddress v4 = InetAddress.getByName("10.1.2.3");
        InetAddress v6 = InetAddress.getByName("::1");
        assertTrue(MetricsAllowlist.permits("127.0.0.1, 10.1.2.3", v4));
        assertTrue(MetricsAllowlist.permits("10.1.0.0/16", v4));
        assertFalse(MetricsAllowlist.permits("10.2.0.0/16", v4));
        assertTrue(MetricsAllowlist.permits("::1", v6));
        assertTrue(MetricsAllowlist.permits("0:0:0:0:0:0:0:1", v6));
        assertFalse(MetricsAllowlist.permits("localhost", InetAddress.getByName("127.0.0.1")));
        assertFalse(MetricsAllowlist.permits("", v4));
        assertFalse(MetricsAllowlist.permits(null, v4));
        assertFalse(MetricsAllowlist.permits("10.1.2.3/bogus,999.1.1.1", v4));
    }

    private static int status(int port, String path, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        return c.getResponseCode();
    }

    private static String body(int port) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/metrics").openConnection();
        return new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    public void theEndpointServesAllowedClientsAndRefusesOthers() throws Exception {
        String[] allowed = {"127.0.0.1"};
        MetricsServer allow = new MetricsServer(0, () -> allowed[0], () -> "fileshares_up{} 1\n");
        int port = allow.start();
        try {
            assertTrue(port > 0);
            assertEquals(200, status(port, "/metrics", "GET"));
            assertEquals("fileshares_up{} 1\n", body(port));
            assertEquals(405, status(port, "/metrics", "POST"));
            allowed[0] = "10.9.9.9";
            assertEquals("the list is read on every request", 403, status(port, "/metrics", "GET"));
            allowed[0] = "";
            assertEquals(403, status(port, "/metrics", "GET"));
            assertEquals(404, status(port, "/other", "GET"));
        } finally {
            allow.stop();
        }
    }

    @Test
    public void aRenderFailureIsAnswered_notThrown() throws Exception {
        MetricsServer s = new MetricsServer(0, () -> "127.0.0.1", () -> {
            throw new IllegalStateException("db down");
        });
        int port = s.start();
        try {
            assertEquals("# render failed\n", body(port));
        } finally {
            s.stop();
        }
    }
}
