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

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloAmbiguousException;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Halo REST client (DESIGN section 4): OAuth client credentials with a shared token cache, call budget, 429 backoff, retry rules,
 * pagination. Reads go through {@link HaloClient}; writes are only reachable through {@link #send} which the outbox writer calls, and
 * only when the global write mode is {@code live} (the client-level dry-run switch).
 *
 * <ul>
 * <li>429: wait {@code Retry-After} or 2/4/8 s with jitter, at most 3 times, each retry taking a new budget slot.</li>
 * <li>401: once, after dropping the token.</li>
 * <li>5xx, timeout or reset on a GET: up to 2 retries. A non-GET is <b>never</b> retried after those (the outcome is unknown).</li>
 * </ul>
 */
public class HaloRestClient implements HaloClient {
    private static final Logger LOG = LogManager.getLogger(HaloRestClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_429_RETRIES = 3;
    private static final int MAX_GET_RETRIES = 2;
    static final int DEFAULT_PAGE_SIZE = 100;
    static final int ASSET_PAGE_SIZE = 50;
    static final int RECURRING_PAGE_SIZE = 10;

    /** Supplies the connection (null when no provider is configured). */
    public interface ConnectionSupplier {
        HaloConnection get();
    }

    private final ConnectionSupplier connections;
    private final HaloTokenCache tokens;
    private final CallBudget budget;
    private final IntSupplier timeoutSeconds;
    private final Supplier<Boolean> writesLive;
    private final HaloMetrics metrics;
    private final CallBudget.Sleeper sleeper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public HaloRestClient(ConnectionSupplier connections, HaloTokenCache tokens, CallBudget budget, IntSupplier timeoutSeconds,
            Supplier<Boolean> writesLive, HaloMetrics metrics, CallBudget.Sleeper sleeper) {
        this.connections = connections;
        this.tokens = tokens;
        this.budget = budget;
        this.timeoutSeconds = timeoutSeconds;
        this.writesLive = writesLive;
        this.metrics = metrics;
        this.sleeper = sleeper;
    }

    @Override
    public boolean isConfigured() {
        return connections.get() != null;
    }

    @Override
    public JsonNode get(String path, Map<String, String> params, CallClass callClass) {
        return request("GET", path, params, null, callClass);
    }

    @Override
    public JsonNode getById(String type, long id, Map<String, String> params, CallClass callClass) {
        return get(type + "/" + id, params, callClass);
    }

    @Override
    public PagedResult page(String path, Map<String, String> params, String listKey, int pageSize, CallClass callClass) {
        int size = pageSize > 0 ? pageSize : defaultPageSize(path, params);
        List<JsonNode> rows = new ArrayList<>();
        long recordCount = -1;
        boolean incomplete = false;
        for (int pageNo = 1; ; pageNo++) {
            Map<String, String> p = new LinkedHashMap<>();
            if (params != null) {
                p.putAll(params);
            }
            p.put("pageinate", "true");
            p.put("page_no", Integer.toString(pageNo));
            p.put("page_size", Integer.toString(size));
            JsonNode node;
            try {
                node = get(path, p, callClass);
            } catch (HaloApiException e) {
                if (pageNo == 1) {
                    throw e;
                }
                LOG.warn("Halo {} page {} failed after {} rows, returning an incomplete result: {}", path, pageNo, rows.size(), e.getMessage());
                incomplete = true;
                break;
            }
            JsonNode arr = listKey == null ? node : (node == null ? null : node.get(listKey));
            int got = 0;
            if (arr != null && arr.isArray()) {
                for (JsonNode r : arr) {
                    rows.add(r);
                    got++;
                }
            }
            if (pageNo == 1 && node != null && node.hasNonNull("record_count")) {
                recordCount = node.get("record_count").asLong();
            }
            if (got < size || (recordCount >= 0 && rows.size() >= recordCount)) {
                break;
            }
        }
        return new PagedResult(rows, incomplete, recordCount);
    }

    static int defaultPageSize(String path, Map<String, String> params) {
        String p = path.startsWith("/") ? path.substring(1) : path;
        if (p.equalsIgnoreCase("Asset")) {
            return ASSET_PAGE_SIZE;
        }
        if (p.equalsIgnoreCase("RecurringInvoice") && params != null && "true".equalsIgnoreCase(params.get("includelines"))) {
            return RECURRING_PAGE_SIZE;
        }
        return DEFAULT_PAGE_SIZE;
    }

    /**
     * A write (or any non-GET). Refused unless {@code halopsa.write.mode} is {@code live}. The body is a JSON array for Halo. Never retried
     * after 5xx, timeout or reset: those throw {@link HaloAmbiguousException}.
     */
    public JsonNode send(String method, String path, String jsonBody, CallClass callClass) {
        if (!"GET".equals(method) && !Boolean.TRUE.equals(writesLive.get())) {
            throw new IllegalStateException("Halo writes are blocked: halopsa.write.mode is not live");
        }
        return request(method, path, null, jsonBody, callClass);
    }

    /** Requests a token (used by testHaloProvider); returns when a token was obtained or throws. */
    public void checkToken(HaloConnection c) {
        try {
            tokens.token(c, this::fetchToken);
        } catch (HaloApiException e) {
            throw e;
        } catch (Exception e) {
            throw new HaloApiException(0, "Halo token request failed: " + e.getMessage(), e);
        }
    }

    /** GET with an explicit connection (testHaloProvider with unsaved credentials). */
    public JsonNode getWith(HaloConnection c, String path, Map<String, String> params, CallClass callClass) {
        return execute(c, "GET", path, params, null, callClass);
    }

    private JsonNode request(String method, String path, Map<String, String> params, String body, CallClass callClass) {
        HaloConnection c = connections.get();
        if (c == null) {
            throw new HaloApiException(0, "No enabled HaloPSA provider is configured");
        }
        return execute(c, method, path, params, body, callClass);
    }

    private JsonNode execute(HaloConnection c, String method, String path, Map<String, String> params, String body, CallClass callClass) {
        boolean isGet = "GET".equals(method);
        int retries429 = 0;
        int retriesTransient = 0;
        boolean replayed401 = false;
        String url = c.getBaseUrl() + "/api/" + (path.startsWith("/") ? path.substring(1) : path) + query(params);
        while (true) {
            budget.acquire(callClass, callClass == CallClass.INTERACTIVE ? 5_000 : 90_000);
            String token;
            try {
                token = tokens.token(c, this::fetchToken);
            } catch (HaloApiException e) {
                throw e;
            } catch (Exception e) {
                throw new HaloApiException(0, "Halo token request failed: " + e.getMessage(), e);
            }
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(Math.max(1, timeoutSeconds.getAsInt())))
                    .header("Authorization", "Bearer " + token).header("Accept", "application/json");
            if (body != null) {
                rb.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
            } else {
                rb.method(method, HttpRequest.BodyPublishers.noBody());
            }
            long t0 = System.nanoTime();
            HttpResponse<String> resp;
            try {
                resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (IOException e) {
                record(method, "error", t0);
                if (!isGet) {
                    throw new HaloAmbiguousException(0, "Halo " + method + " " + path + " outcome unknown: " + e.getClass().getSimpleName(), e);
                }
                if (retriesTransient++ < MAX_GET_RETRIES) {
                    continue;
                }
                throw new HaloApiException(0, "Halo GET " + path + " failed: " + e.getClass().getSimpleName(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new HaloApiException(0, "Interrupted calling Halo", e);
            }
            int status = resp.statusCode();
            record(method, Integer.toString(status), t0);
            if (status >= 200 && status < 300) {
                return parse(resp.body());
            }
            if (status == 404 && isGet) {
                return null;
            }
            if (status == 401 && !replayed401) {
                replayed401 = true;
                tokens.invalidate(c);
                continue;
            }
            if (status == 429 && retries429 < MAX_429_RETRIES) {
                long waitMs = retryAfterMs(resp).orElse(backoffMs(retries429));
                retries429++;
                sleep(waitMs);
                continue;
            }
            if (status >= 500) {
                if (!isGet) {
                    throw new HaloAmbiguousException(status, "Halo " + method + " " + path + " returned " + status + "; outcome unknown", null);
                }
                if (retriesTransient++ < MAX_GET_RETRIES) {
                    continue;
                }
            }
            throw new HaloApiException(status, "Halo " + method + " " + path + " returned " + status + ": " + abbreviate(resp.body()));
        }
    }

    private static java.util.Optional<Long> retryAfterMs(HttpResponse<String> resp) {
        return resp.headers().firstValue("Retry-After").map(v -> {
            try {
                return Long.parseLong(v.trim()) * 1000L;
            } catch (NumberFormatException e) {
                return null;
            }
        });
    }

    /** 2, 4, 8 s plus up to 25% jitter. */
    static long backoffMs(int attempt) {
        long base = 2000L << attempt;
        return base + ThreadLocalRandom.current().nextLong(base / 4 + 1);
    }

    private void sleep(long ms) {
        try {
            sleeper.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new HaloApiException(0, "Interrupted waiting to retry Halo", e);
        }
    }

    private HaloTokenCache.Fetched fetchToken(HaloConnection c) throws Exception {
        String form = "grant_type=client_credentials&client_id=" + enc(c.getClientId()) + "&client_secret=" + enc(c.getClientSecret())
                + "&scope=" + enc(c.getScope());
        String url = c.getAuthUrl() + "/token" + (c.getTenant() == null || c.getTenant().isEmpty() ? "" : "?tenant=" + enc(c.getTenant()));
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(Math.max(1, timeoutSeconds.getAsInt())))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build();
        long t0 = System.nanoTime();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        record("TOKEN", Integer.toString(resp.statusCode()), t0);
        if (resp.statusCode() != 200) {
            if (metrics != null) {
                metrics.counter("halopsa_token_refresh_failures_total", 1);
            }
            throw new HaloApiException(resp.statusCode(), "Halo token request returned " + resp.statusCode());
        }
        JsonNode n = MAPPER.readTree(resp.body());
        if (n == null || !n.hasNonNull("access_token")) {
            throw new HaloApiException(resp.statusCode(), "Halo token response had no access_token");
        }
        return new HaloTokenCache.Fetched(n.get("access_token").asText(), n.hasNonNull("expires_in") ? n.get("expires_in").asLong() : 3600L);
    }

    private void record(String method, String status, long t0) {
        if (metrics != null) {
            metrics.counter("halopsa_api_requests_total", 1, "method", method, "status", status);
            metrics.counter("halopsa_api_request_seconds_sum", (System.nanoTime() - t0) / 1e9);
            metrics.counter("halopsa_api_request_seconds_count", 1);
        }
    }

    private static JsonNode parse(String body) {
        if (body == null || body.trim().isEmpty()) {
            return MAPPER.createObjectNode();
        }
        try {
            return MAPPER.readTree(body);
        } catch (IOException e) {
            throw new HaloApiException(0, "Halo returned unparsable JSON", e);
        }
    }

    private static String query(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return "";
        }
        StringBuilder b = new StringBuilder("?");
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (b.length() > 1) {
                b.append('&');
            }
            b.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return b.toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("\\s+", " ");
        return t.length() > 300 ? t.substring(0, 300) + "..." : t;
    }
}
