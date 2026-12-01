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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Read-only client for the active Ceph mgr. The dashboard and the Prometheus module answer only on the active mgr,
 * so each list of URLs is tried in order until one answers. The password is sent only in the auth request body and
 * never appears in an exception message.
 */
public class CephMgrClient {
    static final String V1 = "application/vnd.ceph.api.v1.0+json";
    /** /api/crush_rule answers 415 to v1.0 on Tentacle. */
    static final String V2 = "application/vnd.ceph.api.v2.0+json";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final List<String> dashboardUrls;
    private final List<String> prometheusUrls;
    private final String username;
    private final String password;
    private final String tlsName;
    private final int timeoutMs;
    private NamedHostSslSocketFactory sslFactory;

    public CephMgrClient(String dashboardUrls, String prometheusUrls, String username, String password, String tlsName, int timeoutMs) {
        this.dashboardUrls = split(dashboardUrls);
        this.prometheusUrls = split(prometheusUrls);
        this.username = username;
        this.password = password;
        this.tlsName = StringUtils.trimToNull(tlsName);
        this.timeoutMs = timeoutMs;
    }

    static List<String> split(String csv) {
        List<String> out = new ArrayList<>();
        if (csv != null) {
            for (String s : csv.split(",")) {
                s = s.trim();
                while (s.endsWith("/")) {
                    s = s.substring(0, s.length() - 1);
                }
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    static class Reply {
        final int status;
        final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    Reply http(String url, String method, String accept, String token, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (c instanceof HttpsURLConnection && tlsName != null) {
            if (sslFactory == null) {
                try {
                    sslFactory = new NamedHostSslSocketFactory(tlsName);
                } catch (GeneralSecurityException e) {
                    throw new IOException("TLS setup failed: " + e.getMessage(), e);
                }
            }
            ((HttpsURLConnection) c).setSSLSocketFactory(sslFactory);
        }
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (accept != null) {
            c.setRequestProperty("Accept", accept);
        }
        if (token != null) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body);
            }
        }
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            try (InputStream i = in) {
                byte[] b = new byte[65536];
                int n;
                while ((n = i.read(b)) > 0) {
                    buf.write(b, 0, n);
                }
            }
        }
        return new Reply(status, buf.toString(StandardCharsets.UTF_8.name()));
    }

    private JsonNode getJson(String base, String path, String accept, String token) throws IOException {
        Reply r = http(base + path, "GET", accept, token, null);
        if (r.status != 200) {
            throw new IOException("GET " + path + " answered HTTP " + r.status);
        }
        JsonNode n = MAPPER.readTree(r.body);
        if (!n.isArray()) {
            throw new IOException("GET " + path + " did not return a list");
        }
        return n;
    }

    /** Pools, EC profiles and CRUSH rules from the first dashboard URL that authenticates; then per-class totals. */
    public CephSnapshot fetch() throws IOException {
        if (dashboardUrls.isEmpty() || prometheusUrls.isEmpty()) {
            throw new IOException("Ceph mgr dashboard and Prometheus URLs are not configured");
        }
        CephSnapshot snap = new CephSnapshot();
        List<String> errors = new ArrayList<>();
        boolean dashboardOk = false;
        for (String base : dashboardUrls) {
            try {
                ObjectNode auth = MAPPER.createObjectNode();
                auth.put("username", username);
                auth.put("password", password);
                Reply r = http(base + "/api/auth", "POST", V1, null, MAPPER.writeValueAsBytes(auth));
                if (r.status != 200 && r.status != 201) {
                    // A standby dashboard answers 503; a wrong login 400/401.
                    throw new IOException("auth answered HTTP " + r.status);
                }
                String token = MAPPER.readTree(r.body).path("token").asText(null);
                if (token == null) {
                    throw new IOException("auth returned no token");
                }
                snap.parsePools(getJson(base, "/api/pool", V1, token));
                snap.parseEcProfiles(getJson(base, "/api/erasure_code_profile", V1, token));
                JsonNode rules;
                try {
                    rules = getJson(base, "/api/crush_rule", V2, token);
                } catch (IOException e) {
                    // Releases before Tentacle serve /api/crush_rule only as v1.0.
                    rules = getJson(base, "/api/crush_rule", V1, token);
                }
                snap.parseCrushRules(rules);
                snap.dashboardUrl = base;
                dashboardOk = true;
                break;
            } catch (IOException | RuntimeException e) {
                errors.add(base + ": " + e.getMessage());
            }
        }
        if (!dashboardOk) {
            throw new IOException("no Ceph dashboard answered: " + String.join("; ", errors));
        }
        boolean promOk = false;
        for (String base : prometheusUrls) {
            try {
                Reply r = http(base + "/metrics", "GET", "text/plain", null, null);
                if (r.status != 200) {
                    throw new IOException("metrics answered HTTP " + r.status);
                }
                if (!snap.parsePrometheus(r.body)) {
                    throw new IOException("no per-class metrics (standby mgr)");
                }
                snap.prometheusUrl = base;
                promOk = true;
                break;
            } catch (IOException | RuntimeException e) {
                errors.add(base + ": " + e.getMessage());
            }
        }
        if (!promOk) {
            throw new IOException("no Ceph mgr Prometheus endpoint answered: " + String.join("; ", errors));
        }
        snap.collected = new Date();
        return snap;
    }
}
