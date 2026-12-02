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

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Microsoft Graph, the one call the directory lane needs (DESIGN 6.2): the number of enabled, member-type users in a group, nested groups included.
 * Client credentials per tenant, the token cached per tenant until five minutes before it expires. Only the count crosses the wire: no member is read.
 * Failures are {@link GraphException}s carrying the HTTP status and the Graph/Entra error code, never a body, token or secret.
 */
public class GraphClient {
    static final String LOGIN = "https://login.microsoftonline.com/";
    static final String GRAPH = "https://graph.microsoft.com/v1.0/";
    static final String SCOPE = "https://graph.microsoft.com/.default";
    static final String FILTER = "accountEnabled eq true and userType eq 'Member'";
    static final long REFRESH_MARGIN_SECONDS = 300L;
    private static final Pattern GUID = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_.]{1,64}$");
    private static final Pattern AADSTS = Pattern.compile("AADSTS\\d{4,7}");
    private static final Pattern INTEGER = Pattern.compile("^\\d{1,18}$");

    private static final class Token {
        final String value;
        final Instant useUntil;

        Token(String value, Instant useUntil) {
            this.value = value;
            this.useUntil = useUntil;
        }
    }

    private final GraphHttp http;
    private final Clock clock;
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();

    public GraphClient(GraphHttp http, Clock clock) {
        this.http = http;
        this.clock = clock;
    }

    public static boolean isGuid(String s) {
        return s != null && GUID.matcher(s).matches();
    }

    /** Forget every cached token (the credentials changed). */
    public void invalidate() {
        tokens.clear();
    }

    /** Enabled member-type users in the group, nested groups included. */
    public long countEnabledMembers(String clientId, String clientSecret, String tenantId, String groupId) {
        if (!isGuid(tenantId) || !isGuid(groupId)) {
            throw new GraphException("invalid tenant or group id");
        }
        String url = GRAPH + "groups/" + groupId + "/transitiveMembers/microsoft.graph.user/$count?%24filter=" + enc(FILTER);
        for (int attempt = 0; ; attempt++) {
            String token = token(clientId, clientSecret, tenantId);
            GraphHttp.Response r = call("GET", url, headers(token), null);
            if (r.status == 401 && attempt == 0) {
                tokens.remove(key(clientId, tenantId)); // revoked or expired early: one fresh token, then give up
                continue;
            }
            if (r.status != 200) {
                throw new GraphException("HTTP " + r.status + codeOf(r.body, "error", "code"));
            }
            String text = r.body.replace("\uFEFF", "").trim();
            if (!INTEGER.matcher(text).matches()) {
                throw new GraphException("bad response");
            }
            return Long.parseLong(text);
        }
    }

    private static Map<String, String> headers(String token) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + token);
        h.put("ConsistencyLevel", "eventual");
        h.put("Accept", "text/plain");
        return h;
    }

    private String token(String clientId, String clientSecret, String tenantId) {
        if (clientId == null || clientId.isEmpty() || clientSecret == null || clientSecret.isEmpty()) {
            throw new GraphException("credentials not set");
        }
        String k = key(clientId, tenantId);
        Token t = tokens.get(k);
        if (t != null && clock.instant().isBefore(t.useUntil)) {
            return t.value;
        }
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Content-Type", "application/x-www-form-urlencoded");
        h.put("Accept", "application/json");
        String form = "grant_type=client_credentials&client_id=" + enc(clientId) + "&client_secret=" + enc(clientSecret) + "&scope=" + enc(SCOPE);
        GraphHttp.Response r = call("POST", LOGIN + tenantId + "/oauth2/v2.0/token", h, form);
        if (r.status != 200) {
            throw new GraphException("token HTTP " + r.status + codeOf(r.body, "error", null) + aadstsOf(r.body));
        }
        try {
            JsonObject o = JsonParser.parseString(r.body).getAsJsonObject();
            String value = o.get("access_token").getAsString();
            long ttl = o.has("expires_in") ? o.get("expires_in").getAsLong() : 0L;
            Token fresh = new Token(value, clock.instant().plusSeconds(Math.max(0L, ttl - REFRESH_MARGIN_SECONDS)));
            tokens.put(k, fresh);
            return value;
        } catch (RuntimeException e) {
            throw new GraphException("token bad response");
        }
    }

    private GraphHttp.Response call(String method, String url, Map<String, String> headers, String body) {
        try {
            return http.send(method, url, headers, body);
        } catch (IOException e) {
            throw new GraphException("network " + e.getClass().getSimpleName());
        }
    }

    private static String key(String clientId, String tenantId) {
        return tenantId + "|" + clientId;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** "/code" from {"error": {"code": ...}} (Graph) or {"error": "code"} (Entra token endpoint); only a short identifier is ever returned. */
    private static String codeOf(String body, String first, String second) {
        try {
            JsonElement e = JsonParser.parseString(body).getAsJsonObject().get(first);
            if (e != null && second != null && e.isJsonObject()) {
                e = e.getAsJsonObject().get(second);
            }
            if (e != null && e.isJsonPrimitive() && CODE.matcher(e.getAsString()).matches()) {
                return "/" + e.getAsString();
            }
        } catch (RuntimeException ignored) {
            // not JSON: the status alone is the class
        }
        return "";
    }

    private static String aadstsOf(String body) {
        try {
            JsonElement d = JsonParser.parseString(body).getAsJsonObject().get("error_description");
            if (d != null && d.isJsonPrimitive()) {
                Matcher m = AADSTS.matcher(d.getAsString());
                if (m.find()) {
                    return " " + m.group();
                }
            }
        } catch (RuntimeException ignored) {
            // not JSON
        }
        return "";
    }
}
