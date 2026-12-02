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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** {@code GET /metrics} in the Prometheus text format, answered only to the allowed addresses (anything else gets 403). */
public class MetricsServer {
    private static final Logger LOG = LogManager.getLogger(MetricsServer.class);

    private final int port;
    private final Supplier<String> allowed;
    private final Supplier<String> body;
    private HttpServer server;

    /** @param body renders the exposition text; it runs inside a {@code ManagedContextRunnable} so it may use the database */
    public MetricsServer(int port, Supplier<String> allowed, Supplier<String> body) {
        this.port = port;
        this.allowed = allowed;
        this.body = body;
    }

    /** Starts listening; returns the bound port, or -1 when it could not (logged, never fatal for the management server). */
    public int start() {
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/metrics", this::handle);
            server.start();
            int bound = server.getAddress().getPort();
            LOG.info("File Shares metrics on port {}", bound);
            return bound;
        } catch (IOException e) {
            LOG.error("Cannot start the File Shares metrics endpoint on port {}: {}", port, e.getMessage());
            server = null;
            return -1;
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        int code;
        byte[] out;
        if (!MetricsAllowlist.permits(allowed.get(), ex.getRemoteAddress().getAddress())) {
            code = 403;
            out = "forbidden\n".getBytes(StandardCharsets.UTF_8);
        } else if (!"GET".equals(ex.getRequestMethod())) {
            code = 405;
            out = "method not allowed\n".getBytes(StandardCharsets.UTF_8);
        } else {
            String[] text = new String[1];
            new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    try {
                        text[0] = body.get();
                    } catch (RuntimeException e) {
                        LOG.warn("File Shares metrics render failed: {}", e.getMessage());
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
