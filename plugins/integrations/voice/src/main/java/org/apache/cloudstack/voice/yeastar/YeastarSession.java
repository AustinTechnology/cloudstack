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

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * One PBX's API session (DESIGN 1.5, YEASTAR-API-CONTRACT section 2). The token is a query parameter, the envelope is {@code errcode}/{@code errmsg},
 * and HTTP 200 comes back even on failure, so every answer is checked.
 *
 * <ul>
 * <li>One cached token per PBX, refreshed at 25 minutes (the lifetime is 30) and released with {@code del_token} by {@link #close()}.</li>
 * <li>{@code get_token} is attempted at most twice before the session refuses further tries: five consecutive failures block the management
 * server's IP on that PBX.</li>
 * <li>Calls are serialised per PBX and spaced at least 200 ms apart (no rate limit is documented, so stay at 5 requests a second).</li>
 * </ul>
 */
public class YeastarSession {
    private static final Logger LOG = LogManager.getLogger(YeastarSession.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String API = "/openapi/v1.0/";
    static final long REFRESH_AFTER_MS = 25L * 60_000L;
    static final int MAX_TOKEN_ATTEMPTS = 2;
    static final long MIN_SPACING_MS = 200L;

    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    private final YeastarConnection conn;
    private final YeastarTransport transport;
    private final LongSupplier clock;
    private final Sleeper sleeper;
    private String accessToken;
    private long tokenAt;
    private int tokenFailures;
    private long lastCallAt;

    public YeastarSession(YeastarConnection conn, YeastarTransport transport, LongSupplier clock, Sleeper sleeper) {
        this.conn = conn;
        this.transport = transport;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    public YeastarSession(YeastarConnection conn) {
        this(conn, new JdkYeastarTransport(conn.tlsSha256), System::currentTimeMillis, Thread::sleep);
    }

    public String baseUrl() {
        return conn.baseUrl;
    }

    // ---------------------------------------------------------------- envelope

    private JsonNode parse(String body) {
        try {
            JsonNode n = MAPPER.readTree(body);
            if (n == null || !n.has("errcode")) {
                throw new YeastarException("Unexpected answer from the PBX (no errcode)");
            }
            return n;
        } catch (IOException e) {
            throw new YeastarException("The PBX did not return JSON");
        }
    }

    private static void check(JsonNode n) {
        int code = n.path("errcode").asInt(-1);
        if (code != 0) {
            StringBuilder m = new StringBuilder("PBX error ").append(code).append(' ').append(n.path("errmsg").asText(""));
            if (n.hasNonNull("submsg")) {
                m.append(": ").append(n.get("submsg").asText());
            }
            if (n.has("invalid_param_list")) {
                m.append(" invalid=").append(n.get("invalid_param_list"));
            }
            if (n.has("duplicate_field_list")) {
                m.append(" duplicate=").append(n.get("duplicate_field_list"));
            }
            throw new YeastarException(m.toString(), code);
        }
    }

    private void space() {
        long wait = lastCallAt + MIN_SPACING_MS - clock.getAsLong();
        if (wait > 0) {
            try {
                sleeper.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        lastCallAt = clock.getAsLong();
    }

    // ---------------------------------------------------------------- token

    private void obtainToken() {
        if (tokenFailures >= MAX_TOKEN_ATTEMPTS) {
            throw new YeastarException("get_token failed " + tokenFailures + " times; not retrying so the PBX does not block this server (5 failures lock the IP). "
                    + "Check the Client ID and Secret, then update the PBX.");
        }
        ObjectNode body = MAPPER.createObjectNode();
        body.put("username", conn.clientId);
        body.put("password", conn.secret());
        try {
            space();
            JsonNode n = parse(transport.post(conn.baseUrl + API + "get_token", MAPPER.writeValueAsString(body)));
            check(n);
            accessToken = n.path("access_token").asText(null);
            if (accessToken == null) {
                throw new YeastarException("get_token returned no access_token");
            }
            tokenAt = clock.getAsLong();
            tokenFailures = 0;
        } catch (YeastarException e) {
            tokenFailures++;
            accessToken = null;
            throw e;
        } catch (IOException e) {
            tokenFailures++;
            accessToken = null;
            throw new YeastarException("get_token failed: " + e.getMessage(), e);
        }
    }

    private String token() {
        if (accessToken == null || clock.getAsLong() - tokenAt >= REFRESH_AFTER_MS) {
            obtainToken();
        }
        return accessToken;
    }

    /** Clears the failure latch after an admin corrected the credentials. */
    public synchronized void reset() {
        tokenFailures = 0;
        accessToken = null;
    }

    // ---------------------------------------------------------------- calls

    private static String query(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            sb.append('&').append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    /** {@code GET} (reads, and the API's deletes). Retries once with a fresh token on 10004 (token expired). */
    public synchronized JsonNode get(String endpoint, Map<String, String> params) {
        return call(endpoint, params, null, true);
    }

    public synchronized JsonNode post(String endpoint, JsonNode body) {
        return call(endpoint, null, body, true);
    }

    /** A call that carries no token, such as {@code wizard/initial_setup} on a fresh PBX. */
    public synchronized JsonNode postNoToken(String endpoint, JsonNode body) {
        try {
            space();
            JsonNode n = parse(transport.post(conn.baseUrl + API + endpoint, MAPPER.writeValueAsString(body)));
            check(n);
            return n;
        } catch (IOException e) {
            throw new YeastarException(endpoint + " failed: " + e.getMessage(), e);
        }
    }

    private JsonNode call(String endpoint, Map<String, String> params, JsonNode body, boolean retry) {
        String url = conn.baseUrl + API + endpoint + "?access_token=" + URLEncoder.encode(token(), StandardCharsets.UTF_8)
                + (params == null ? "" : query(params));
        try {
            space();
            String answer = body == null ? transport.get(url) : transport.post(url, MAPPER.writeValueAsString(body));
            JsonNode n = parse(answer);
            if (n.path("errcode").asInt(-1) == 10004 && retry) {
                accessToken = null;
                return call(endpoint, params, body, false);
            }
            check(n);
            return n;
        } catch (IOException e) {
            throw new YeastarException(endpoint + " failed: " + e.getMessage(), e);
        }
    }

    public Map<String, String> page(int page, int size) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("page", String.valueOf(page));
        m.put("page_size", String.valueOf(size));
        return m;
    }

    /** Releases the token ({@code del_token}). Called at shutdown and when a PBX is unregistered; best effort. */
    public synchronized void close() {
        if (accessToken == null) {
            return;
        }
        try {
            space();
            transport.get(conn.baseUrl + API + "del_token?access_token=" + URLEncoder.encode(accessToken, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            LOG.debug("del_token failed for {}: {}", conn.baseUrl, e.getMessage());
        } finally {
            accessToken = null;
        }
    }
}
