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
package org.apache.cloudstack.voice.carrier.otw;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** The production transport: one {@link HttpClient} with its own cookie store per provider, so SESSID is never shared. */
public class JdkOtwTransport implements OtwTransport {
    private static final String UA = "Mozilla/5.0 (cloudstack-voice)";

    private final String baseUrl;
    private final HttpClient http;

    public JdkOtwTransport(String baseUrl) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL)
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    }

    static String encode(java.util.List<String[]> pairs) {
        StringBuilder sb = new StringBuilder();
        for (String[] p : pairs) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(p[0], StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(p[1] == null ? "" : p[1], StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    @Override
    public Response execute(Request r) throws IOException {
        String url = baseUrl + r.path;
        if (!r.query.isEmpty()) {
            url += (r.path.contains("?") ? "&" : "?") + encode(r.query);
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(r.timeoutSeconds)).header("User-Agent", UA)
                .header("Referer", baseUrl + r.path);
        for (java.util.Map.Entry<String, String> h : r.headers.entrySet()) {
            b.header(h.getKey(), h.getValue());
        }
        if (r.form != null) {
            b.header("Content-Type", "application/x-www-form-urlencoded");
            b.method(r.method, HttpRequest.BodyPublishers.ofString(encode(r.form)));
        } else {
            b.method(r.method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<byte[]> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            return new Response(resp.statusCode(), resp.uri().getPath(), resp.headers().firstValue("Content-Type").orElse(""), resp.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }
}
