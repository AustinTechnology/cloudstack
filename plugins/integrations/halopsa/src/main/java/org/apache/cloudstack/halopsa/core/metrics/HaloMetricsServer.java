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
package org.apache.cloudstack.halopsa.core.metrics;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Embedded {@code /metrics} endpoint with a source-address allowlist (the Site Connections exporter pattern). Off unless {@code halopsa.metrics.port} is set. */
public class HaloMetricsServer {
    private static final Logger LOG = LogManager.getLogger(HaloMetricsServer.class);

    private final int port;
    private final Supplier<String> allowed;
    private final Supplier<String> body;
    private HttpServer server;

    /** @param body renders the full exposition text; it runs inside a {@code ManagedContextRunnable} so it may use DAOs */
    public HaloMetricsServer(int port, Supplier<String> allowed, Supplier<String> body) {
        this.port = port;
        this.allowed = allowed;
        this.body = body;
    }

    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/metrics", this::handle);
            server.start();
            LOG.info("HaloPSA metrics on port {}", port);
        } catch (IOException e) {
            LOG.error("Cannot start the HaloPSA metrics endpoint on port {}: {}", port, e.getMessage());
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        String remote = ex.getRemoteAddress().getAddress().getHostAddress();
        Set<String> ok = new HashSet<>(Arrays.asList(StringUtils.defaultString(allowed.get()).split("\\s*,\\s*")));
        int code;
        byte[] out;
        if (!ok.contains(remote)) {
            code = 403;
            out = "forbidden\n".getBytes(StandardCharsets.UTF_8);
        } else {
            String[] text = new String[1];
            new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    try {
                        text[0] = body.get();
                    } catch (RuntimeException e) {
                        LOG.warn("HaloPSA metrics render failed: {}", e.getMessage());
                        text[0] = "# render failed\n";
                    }
                }
            }.run();
            code = 200;
            out = text[0].getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/plain; version=0.0.4; charset=utf-8");
        }
        ex.sendResponseHeaders(code, out.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(out);
        }
    }
}
