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
package org.apache.cloudstack.recoverylabs.core.pve;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Map;
import java.util.StringJoiner;

import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;

import org.apache.cloudstack.utils.security.SSLUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpDelete;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.conn.ssl.NoopHostnameVerifier;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.util.EntityUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.utils.nio.TrustAllManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * A thin Proxmox VE REST client with API-token auth, shared by the restore, sandbox and evidence lanes so that three lanes do not write three clients
 * (DESIGN 3.2, 6, 7). It knows only the transport: the {@code /api2/json} prefix, the {@code PVEAPIToken} header, form-encoded writes and the
 * {@code data} envelope. What to call is each lane's business. The token secret exists only in memory and is never logged.
 */
public class PveRest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String baseUrl;
    private final String authorization;
    private final HttpClient httpClient;

    /**
     * @param apiUrl for example {@code https://p3-hv03.example:8006}
     * @param tokenId {@code user@realm!tokenname}
     */
    public PveRest(String apiUrl, String tokenId, String tokenSecret, boolean validateCertificate, int timeoutSeconds) throws GeneralSecurityException {
        this.baseUrl = StringUtils.removeEnd(apiUrl.trim(), "/") + "/api2/json";
        this.authorization = "PVEAPIToken=" + tokenId + "=" + tokenSecret;
        RequestConfig config = RequestConfig.custom().setConnectTimeout(timeoutSeconds * 1000).setConnectionRequestTimeout(timeoutSeconds * 1000)
                .setSocketTimeout(timeoutSeconds * 1000).build();
        HttpClientBuilder builder = HttpClientBuilder.create().setDefaultRequestConfig(config);
        if (!validateCertificate) {
            SSLContext context = SSLUtils.getSSLContext();
            context.init(null, new X509TrustManager[]{new TrustAllManager()}, new SecureRandom());
            builder.setSSLSocketFactory(new SSLConnectionSocketFactory(context, NoopHostnameVerifier.INSTANCE));
        }
        this.httpClient = builder.build();
    }

    /** @return the {@code data} node of the reply */
    public JsonNode get(String path, Map<String, String> query) {
        return send(new HttpGet(url(path, query)));
    }

    public JsonNode post(String path, Map<String, String> form) {
        HttpPost r = new HttpPost(url(path, null));
        r.setEntity(new StringEntity(encode(form), ContentType.APPLICATION_FORM_URLENCODED));
        return send(r);
    }

    public JsonNode put(String path, Map<String, String> form) {
        HttpPut r = new HttpPut(url(path, null));
        r.setEntity(new StringEntity(encode(form), ContentType.APPLICATION_FORM_URLENCODED));
        return send(r);
    }

    public JsonNode delete(String path, Map<String, String> query) {
        return send(new HttpDelete(url(path, query)));
    }

    private JsonNode send(HttpRequestBase request) {
        request.setHeader(HttpHeaders.AUTHORIZATION, authorization);
        request.setHeader(HttpHeaders.ACCEPT, "application/json");
        String what = request.getMethod() + " " + request.getURI().getPath();
        try {
            HttpResponse response = httpClient.execute(request);
            int status = response.getStatusLine().getStatusCode();
            String body = response.getEntity() == null ? "" : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            if (status < 200 || status >= 300) {
                String reason = StringUtils.defaultIfBlank(response.getStatusLine().getReasonPhrase(), "");
                throw new CloudRuntimeException(String.format("Proxmox API %s failed with HTTP %d %s", what, status, reason).trim());
            }
            if (StringUtils.isBlank(body)) {
                return MAPPER.createObjectNode();
            }
            JsonNode root = MAPPER.readTree(body);
            return root.has("data") ? root.get("data") : root;
        } catch (IOException e) {
            throw new CloudRuntimeException(String.format("Proxmox API %s failed: %s", what, e.getMessage()), e);
        } finally {
            request.releaseConnection();
        }
    }

    private String url(String path, Map<String, String> query) {
        String p = path.startsWith("/") ? path : "/" + path;
        if (query == null || query.isEmpty()) {
            return baseUrl + p;
        }
        return baseUrl + p + "?" + encode(query);
    }

    private static String encode(Map<String, String> params) {
        StringJoiner q = new StringJoiner("&");
        if (params != null) {
            params.forEach((k, v) -> q.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8)));
        }
        return q.toString();
    }
}
