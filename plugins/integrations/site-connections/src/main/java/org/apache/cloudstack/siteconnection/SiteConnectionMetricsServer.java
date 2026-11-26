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
package org.apache.cloudstack.siteconnection;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Prometheus text endpoint (/metrics) with the state, latency, line and usage of every site connection. */
public class SiteConnectionMetricsServer {
    private static final Logger LOG = LogManager.getLogger(SiteConnectionMetricsServer.class);
    private static final String[] STATES = {"Connected", "Down", "Issue", "Maintenance", "Unknown", "Inactive"};

    private final SiteConnectionManagerImpl mgr;
    private final SiteConnectionStore store;
    private final int port;
    private HttpServer server;

    SiteConnectionMetricsServer(SiteConnectionManagerImpl mgr, SiteConnectionStore store, int port) {
        this.mgr = mgr;
        this.store = store;
        this.port = port;
    }

    void start() {
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/metrics", this::handle);
            server.start();
            LOG.info("Site connection metrics on port {}", port);
        } catch (IOException e) {
            LOG.error("Cannot start the site connection metrics endpoint on port {}: {}", port, e.getMessage());
        }
    }

    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        String remote = ex.getRemoteAddress().getAddress().getHostAddress();
        Set<String> allowed = new HashSet<>(Arrays.asList(StringUtils.defaultString(SiteConnectionManagerImpl.MetricsAllowed.value()).split("\\s*,\\s*")));
        byte[] body;
        int code;
        if (!allowed.contains(remote)) {
            code = 403;
            body = "forbidden\n".getBytes(StandardCharsets.UTF_8);
        } else {
            String[] text = new String[1];
            new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    text[0] = render();
                }
            }.run();
            code = 200;
            body = text[0].getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/plain; version=0.0.4; charset=utf-8");
        }
        ex.sendResponseHeaders(code, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    private static String esc(String s) {
        return StringUtils.defaultString(s).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    String render() {
        StringBuilder b = new StringBuilder();
        List<SiteConnectionVO> conns = mgr.activeConnections();
        List<Long> ids = new ArrayList<>();
        for (SiteConnectionVO c : conns) {
            ids.add(c.getId());
        }
        Map<Long, SiteConnectionStore.State> states = store.states(ids);
        Date now = new Date();
        Map<Long, Map<String, Double>> latest = store.latestSamples(new Date(now.getTime() - 3L * 24 * 3600_000L));
        b.append("# HELP site_connection_up 1 when the connection is Connected, 0 when Down or Issue.\n# TYPE site_connection_up gauge\n");
        StringBuilder state = new StringBuilder("# HELP site_connection_state Live state of the connection (one series per state).\n# TYPE site_connection_state gauge\n");
        StringBuilder ping = new StringBuilder("# HELP site_connection_ping_rtt_ms Last ping round trip from the management server.\n# TYPE site_connection_ping_rtt_ms gauge\n");
        StringBuilder line = new StringBuilder("# HELP site_connection_line Latest line state values (sync and attainable in kbps, snr and attenuation in dB).\n# TYPE site_connection_line gauge\n");
        StringBuilder usage = new StringBuilder("# HELP site_connection_usage_bytes Carrier-reported usage for the current day (Australia/Perth).\n# TYPE site_connection_usage_bytes gauge\n");
        StringBuilder maint = new StringBuilder("# HELP site_connection_maintenance 1 while a carrier outage or maintenance window is active.\n# TYPE site_connection_maintenance gauge\n");
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Australia/Perth"));
        Date dayStart = Date.from(today.atStartOfDay(java.time.ZoneOffset.UTC).toInstant());
        for (SiteConnectionVO c : conns) {
            DomainVO d = mgr.domainOf(c);
            String labels = String.format("id=\"%s\",name=\"%s\",domain=\"%s\",technology=\"%s\",type=\"%s\",service=\"%s\"",
                    c.getUuid(), esc(c.getName()), esc(d == null ? "" : d.getPath()), esc(c.getTechnology()), esc(c.getConnectionType()), esc(c.getExternalId()));
            SiteConnectionStore.State st = states.get(c.getId());
            String s = st == null ? "Unknown" : st.state;
            if ("Connected".equals(s) || "Down".equals(s) || "Issue".equals(s)) {
                b.append("site_connection_up{").append(labels).append("} ").append("Connected".equals(s) ? 1 : 0).append('\n');
            }
            for (String x : STATES) {
                state.append("site_connection_state{").append(labels).append(",state=\"").append(x).append("\"} ").append(x.equals(s) ? 1 : 0).append('\n');
            }
            maint.append("site_connection_maintenance{").append(labels).append("} ").append("Maintenance".equals(s) ? 1 : 0).append('\n');
            if (st != null && Boolean.TRUE.equals(st.pingOk) && st.pingRttMs != null) {
                ping.append("site_connection_ping_rtt_ms{").append(labels).append("} ").append(st.pingRttMs).append('\n');
            }
            Map<String, Double> m = latest.get(c.getId());
            if (m != null) {
                for (Map.Entry<String, Double> e : m.entrySet()) {
                    if (!e.getKey().startsWith("ping_")) {
                        line.append("site_connection_line{").append(labels).append(",metric=\"").append(e.getKey()).append("\"} ").append(e.getValue()).append('\n');
                    }
                }
            }
            for (SiteConnectionStore.Usage u : store.usage(c.getId(), dayStart, dayStart)) {
                if (u.download != null) {
                    usage.append("site_connection_usage_bytes{").append(labels).append(",direction=\"download\"} ").append(u.download).append('\n');
                }
                if (u.upload != null) {
                    usage.append("site_connection_usage_bytes{").append(labels).append(",direction=\"upload\"} ").append(u.upload).append('\n');
                }
            }
        }
        return b.append(state).append(ping).append(line).append(usage).append(maint).toString();
    }
}
