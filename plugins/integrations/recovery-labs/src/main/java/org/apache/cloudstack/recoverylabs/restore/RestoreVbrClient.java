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
package org.apache.cloudstack.recoverylabs.restore;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;

import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.utils.security.SSLUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The restore lane's copy of core's {@code VbrRestClient}: the same OAuth transport, paging and error mapping, with the calls the restore lane adds
 * (stop an Instant Recovery session, restore as a new VM, the plug-in's session and job lists, repository rescan, unpublish). Core's copy stays core's.
 * Never logs a request body or a token: Veeam error bodies carry an error code and a message only.
 */
public class RestoreVbrClient implements VeeamApi {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int PAGE = 500;

    private final String baseUrl;
    private final String apiVersion;
    private final String username;
    private final String password;
    private final String plugin;
    private final HttpClient httpClient;
    private String accessToken;

    /** @param pluginExtensionId the Veeam Proxmox plug-in's extension id; null or blank means the id every Veeam server uses */
    public RestoreVbrClient(String url, String username, String password, String pluginExtensionId, boolean validateCertificate, int timeoutSeconds)
            throws NoSuchAlgorithmException, KeyManagementException {
        this.baseUrl = StringUtils.removeEnd(url.trim(), "/");
        this.apiVersion = VbrRestClient.DEFAULT_API_VERSION;
        this.username = username;
        this.password = password;
        this.plugin = StringUtils.isBlank(pluginExtensionId) ? VbrRestClient.PROXMOX_PLUGIN : "/extension/" + pluginExtensionId.trim() + "/api/v1";
        RequestConfig config = RequestConfig.custom().setConnectTimeout(timeoutSeconds * 1000)
                .setConnectionRequestTimeout(timeoutSeconds * 1000).setSocketTimeout(timeoutSeconds * 1000).build();
        HttpClientBuilder builder = HttpClientBuilder.create().setDefaultRequestConfig(config);
        if (!validateCertificate) {
            SSLContext context = SSLUtils.getSSLContext();
            context.init(null, new X509TrustManager[]{new TrustAllManager()}, new SecureRandom());
            builder.setSSLSocketFactory(new SSLConnectionSocketFactory(context, NoopHostnameVerifier.INSTANCE));
        }
        this.httpClient = builder.build();
    }

    // ---- public REST ----

    @Override
    public List<VbrRestClient.RestorePoint> restorePoints(String backupObjectId) {
        List<VbrRestClient.RestorePoint> points = new ArrayList<>();
        for (JsonNode n : getAll("/api/v1/backupObjects/" + enc(backupObjectId) + "/restorePoints")) {
            VbrRestClient.RestorePoint p = new VbrRestClient.RestorePoint();
            p.id = text(n, "id");
            p.creationTime = text(n, "creationTime");
            p.type = text(n, "type");
            p.backupId = text(n, "backupId");
            p.backupFileId = text(n, "backupFileId");
            n.path("allowedOperations").forEach(op -> p.allowedOperations.add(op.asText()));
            points.add(p);
        }
        return points;
    }

    @Override
    public JsonNode backupObject(String backupObjectId) {
        return send(new HttpGet(url("/api/v1/backupObjects/" + enc(backupObjectId), null)), null);
    }

    @Override
    public List<JsonNode> backupObjects() {
        return getAll("/api/v1/backupObjects");
    }

    @Override
    public String backupName(String backupId) {
        return text(send(new HttpGet(url("/api/v1/backups/" + enc(backupId), null)), null), "name");
    }

    @Override
    public List<String> repositoryIds() {
        List<String> ids = new ArrayList<>();
        for (JsonNode n : getAll("/api/v1/backupInfrastructure/repositories")) {
            ids.add(text(n, "id"));
        }
        return ids;
    }

    @Override
    public void rescanRepositories(List<String> repositoryIds) {
        ObjectNode body = MAPPER.createObjectNode();
        ArrayNode ids = body.putArray("repositoryIds");
        repositoryIds.forEach(ids::add);
        send(new HttpPost(url("/api/v1/backupInfrastructure/repositories/rescan", null)), body.toString());
    }

    @Override
    public void unpublish(String mountId) {
        send(new HttpPost(url("/api/v1/dataIntegration/" + enc(mountId) + "/unpublish", null)), "{}");
    }

    @Override
    public boolean publishExists(String mountId) {
        try {
            send(new HttpGet(url("/api/v1/dataIntegration/" + enc(mountId), null)), null);
            return true;
        } catch (CloudRuntimeException e) {
            if (e.getMessage() != null && e.getMessage().contains("HTTP 404")) {
                return false;
            }
            throw e;
        }
    }

    // ---- Veeam Plug-in for Proxmox VE ----

    @Override
    public JsonNode restorePointMetadata(String restorePointId) {
        return send(new HttpGet(url(plugin + "/restorePoints/" + enc(restorePointId) + "/metadata", null)), null);
    }

    @Override
    public JsonNode clusters() {
        return results(send(new HttpGet(url(plugin + "/proxmox/clusters", null)), null));
    }

    @Override
    public JsonNode nodes(String clusterId) {
        return results(send(new HttpGet(url(plugin + "/proxmox/clusters/" + enc(clusterId) + "/nodes", null)), null));
    }

    @Override
    public JsonNode instantRecoveryStorage(String nodeId) {
        return results(send(new HttpGet(url(plugin + "/proxmox/clusters/" + enc(nodeId) + "/instantRecoveryCompatibleStorageContainers", null)), null));
    }

    @Override
    public String inventoryVmId(String smbiosUuid) {
        String prefix = smbiosUuid.toLowerCase() + ":";
        JsonNode page = send(new HttpGet(url(plugin + "/inventory", Map.of("limit", "10000", "offset", "0"))), null);
        for (JsonNode o : results(page)) {
            String id = text(o, "id");
            if ("VirtualMachine".equals(text(o, "type")) && id != null && id.toLowerCase().startsWith(prefix)) {
                return id;
            }
        }
        return null;
    }

    @Override
    public String startInstantRecovery(ObjectNode body) {
        String id = text(send(new HttpPost(url(plugin + "/instantRecovery", null)), body.toString()), "sessionId");
        if (StringUtils.isBlank(id)) {
            throw new CloudRuntimeException("The Veeam Proxmox plug-in started no Instant Recovery session");
        }
        return id;
    }

    @Override
    public VbrRestClient.Session instantRecoverySession(String sessionId) {
        JsonNode n = send(new HttpGet(url(plugin + "/instantRecovery/sessions/" + enc(sessionId), null)), null);
        VbrRestClient.Session s = new VbrRestClient.Session();
        s.id = text(n, "id");
        s.state = text(n, "state");
        s.result = text(n, "result");
        String status = text(n, "status");
        s.message = "Success".equalsIgnoreCase(status) || "Running".equalsIgnoreCase(status) ? null : status;
        return s;
    }

    @Override
    public void stopInstantRecoverySession(String sessionId) {
        send(new HttpPost(url(plugin + "/instantRecovery/sessions/" + enc(sessionId) + "/stop", null)), "{}");
    }

    @Override
    public String startRestore(ObjectNode body) {
        String id = text(send(new HttpPost(url(plugin + "/restorePoints/restore", null)), body.toString()), "sessionId");
        if (StringUtils.isBlank(id)) {
            throw new CloudRuntimeException("The Veeam Proxmox plug-in started no restore session");
        }
        return id;
    }

    @Override
    public VbrRestClient.Session restoreSession(String sessionId) {
        JsonNode n = send(new HttpGet(url(plugin + "/sessions/" + enc(sessionId), null)), null);
        VbrRestClient.Session s = new VbrRestClient.Session();
        s.id = sessionId;
        s.state = text(n, "state");
        s.result = text(n, "status");
        for (JsonNode event : n.path("progressState").path("events")) {
            if (!"Information".equalsIgnoreCase(text(event, "severity"))) {
                s.message = text(event, "message");
            }
        }
        return s;
    }

    @Override
    public void stopSession(String sessionId) {
        send(new HttpPost(url(plugin + "/sessions/" + enc(sessionId) + "/stop", null)), "{}");
    }

    @Override
    public List<PluginSession> sessions(int limit) {
        List<PluginSession> out = new ArrayList<>();
        JsonNode page = send(new HttpGet(url(plugin + "/sessions", Map.of("limit", String.valueOf(limit), "offset", "0"))), null);
        for (JsonNode n : results(page)) {
            PluginSession s = new PluginSession();
            s.id = text(n, "id");
            s.name = text(n, "name");
            s.description = text(n, "description");
            s.type = text(n, "sessionType");
            s.state = text(n, "state");
            s.result = text(n, "result");
            s.status = text(n, "status");
            out.add(s);
        }
        return out;
    }

    @Override
    public JsonNode jobs() {
        return results(send(new HttpGet(url(plugin + "/jobs", Map.of("limit", "1000", "offset", "0"))), null));
    }

    /** The plug-in answers lists as {"results": [...]}; some calls as a bare array. */
    private static JsonNode results(JsonNode n) {
        return n.has("results") ? n.get("results") : n;
    }

    // ---- transport ----

    private List<JsonNode> getAll(String path) {
        List<JsonNode> items = new ArrayList<>();
        int skip = 0;
        while (true) {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("skip", String.valueOf(skip));
            query.put("limit", String.valueOf(PAGE));
            JsonNode page = send(new HttpGet(url(path, query)), null);
            JsonNode data = page.path("data");
            data.forEach(items::add);
            long total = page.path("pagination").path("total").asLong(items.size());
            if (data.size() == 0 || items.size() >= total) {
                return items;
            }
            skip += data.size();
        }
    }

    private synchronized String token() {
        if (accessToken == null) {
            HttpPost post = new HttpPost(baseUrl + "/api/oauth2/token");
            post.setHeader("x-api-version", apiVersion);
            String form = "grant_type=password&username=" + enc(username) + "&password=" + enc(password);
            post.setEntity(new StringEntity(form, ContentType.APPLICATION_FORM_URLENCODED));
            JsonNode n = execute(post, false);
            accessToken = text(n, "access_token");
            if (StringUtils.isBlank(accessToken)) {
                throw new CloudRuntimeException("Veeam REST API login returned no access token");
            }
        }
        return accessToken;
    }

    private JsonNode send(HttpRequestBase request, String jsonBody) {
        request.setHeader("x-api-version", apiVersion);
        request.setHeader(HttpHeaders.ACCEPT, "application/json");
        if (request instanceof HttpEntityEnclosingRequestBase) {
            ((HttpEntityEnclosingRequestBase) request).setEntity(new StringEntity(jsonBody == null ? "{}" : jsonBody, ContentType.APPLICATION_JSON));
        }
        try {
            request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token());
            return execute(request, true);
        } catch (TokenExpired e) {
            synchronized (this) {
                accessToken = null;
            }
            request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token());
            return execute(request, false);
        }
    }

    private static class TokenExpired extends RuntimeException {
    }

    private JsonNode execute(HttpRequestBase request, boolean retryOn401) {
        String what = request.getMethod() + " " + request.getURI().getPath();
        try {
            HttpResponse response = httpClient.execute(request);
            int status = response.getStatusLine().getStatusCode();
            String body = response.getEntity() == null ? "" : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            if (status == 401 && retryOn401) {
                throw new TokenExpired();
            }
            if (status < 200 || status >= 300) {
                JsonNode error = StringUtils.isBlank(body) ? MAPPER.createObjectNode() : MAPPER.readTree(body);
                String message = StringUtils.firstNonBlank(error.path("message").asText(""), error.path("detail").asText(""), error.path("title").asText(""), "");
                throw new CloudRuntimeException(String.format("Veeam REST API %s failed with HTTP %d %s", what, status, message).trim());
            }
            return StringUtils.isBlank(body) ? MAPPER.createObjectNode() : MAPPER.readTree(body);
        } catch (IOException e) {
            throw new CloudRuntimeException(String.format("Veeam REST API %s failed: %s", what, e.getMessage()), e);
        } finally {
            request.releaseConnection();
        }
    }

    private String url(String path, Map<String, String> query) {
        if (query == null || query.isEmpty()) {
            return baseUrl + path;
        }
        StringJoiner q = new StringJoiner("&");
        query.forEach((k, v) -> q.add(enc(k) + "=" + enc(v)));
        return baseUrl + path + "?" + q;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
