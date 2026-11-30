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
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.apache.cloudstack.framework.extensions.credentials;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Fixed-endpoint, CA-pinned OpenBao KV v2 resolver. */
public final class OpenBaoCredentialResolver implements AutoCloseable {
    public enum Failure { CONFIGURATION, NOT_FOUND_OR_DENIED, UNAVAILABLE, TLS_FAILURE, INVALID_RESPONSE }

    public static final class ResolverException extends Exception {
        private final Failure failure;
        ResolverException(Failure failure) { super("Credential resolution failed: " + failure); this.failure = failure; }
        public Failure failure() { return failure; }
    }

    private static final int MAX_RESPONSE_BYTES = 65536;
    private final URI endpoint;
    private final HttpClient client;
    private final char[] roleId;
    private final Set<CredentialRef> allowedCredentials;
    private char[] secretId;

    /** Endpoint, allowlist and auth values come from operator-controlled server configuration. */
    public OpenBaoCredentialResolver(URI endpoint, Path caCertificate, char[] roleId, char[] secretId,
                                     Set<CredentialRef> allowedCredentials)
            throws ResolverException {
        if (endpoint == null || !"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getUserInfo() != null || endpoint.getQuery() != null || endpoint.getFragment() != null
                || !(endpoint.getPath().isEmpty() || "/".equals(endpoint.getPath()) || "/v1".equals(endpoint.getPath()))
                || caCertificate == null || roleId == null || secretId == null || allowedCredentials == null
                || allowedCredentials.isEmpty()) {
            throw new ResolverException(Failure.CONFIGURATION);
        }
        this.endpoint = endpoint.resolve("/v1/");
        this.roleId = roleId.clone();
        this.secretId = secretId.clone();
        this.allowedCredentials = Set.copyOf(allowedCredentials);
        try {
            KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
            trust.load(null);
            try (var input = Files.newInputStream(caCertificate)) {
                java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(input)
                        .forEach(certificate -> {
                            try { trust.setCertificateEntry("bao-ca-" + trust.size(), certificate); }
                            catch (Exception e) { throw new IllegalStateException(); }
                        });
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(trust);
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(null, tmf.getTrustManagers(), null);
            this.client = HttpClient.newBuilder().sslContext(ssl).connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NEVER).build();
        } catch (Exception e) {
            Arrays.fill(this.roleId, '\0');
            Arrays.fill(this.secretId, '\0');
            throw new ResolverException(Failure.CONFIGURATION);
        }
    }

    public ResolvedCredential resolve(CredentialRef ref) throws ResolverException {
        if (ref == null || !allowedCredentials.contains(ref))
            throw new ResolverException(Failure.NOT_FOUND_OR_DENIED);
        String token = login();
        String path = "kv/data/hvmigrate/" + ref.resourceId() + "/" + ref.kind().path();
        JsonObject response = send("GET", path, token, null);
        try {
            JsonObject fields = response.getAsJsonObject("data").getAsJsonObject("data");
            String secret = fields.get(ref.kind().field()).getAsString();
            String username = fields.has("username") && !fields.get("username").isJsonNull()
                    ? fields.get("username").getAsString() : null;
            if (secret.isEmpty() || (ref.kind().usernameRequired() && (username == null || username.isBlank()))) {
                throw new ResolverException(Failure.INVALID_RESPONSE);
            }
            return new ResolvedCredential(username, secret.toCharArray());
        } catch (ResolverException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ResolverException(Failure.INVALID_RESPONSE);
        }
    }

    private synchronized String login() throws ResolverException {
        if (secretId == null) throw new ResolverException(Failure.CONFIGURATION);
        String role = new String(roleId);
        String secret = new String(secretId);
        JsonObject response = send("POST", "auth/approle/login", null, Map.of("role_id", role, "secret_id", secret));
        try { return response.getAsJsonObject("auth").get("client_token").getAsString(); }
        catch (RuntimeException e) { throw new ResolverException(Failure.INVALID_RESPONSE); }
    }

    private JsonObject send(String method, String path, String token, Map<String, String> body)
            throws ResolverException {
        try {
            URI target = endpoint.resolve(path);
            HttpRequest.Builder builder = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json");
            if (token != null) builder.header("X-Vault-Token", token);
            if (body != null) builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(new com.google.gson.Gson().toJson(body)));
            else builder.method(method, HttpRequest.BodyPublishers.noBody());
            HttpResponse<java.io.InputStream> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            try (java.io.InputStream stream = response.body()) {
                if (response.statusCode() == 403 || response.statusCode() == 404)
                    throw new ResolverException(Failure.NOT_FOUND_OR_DENIED);
                if (response.statusCode() < 200 || response.statusCode() >= 300)
                    throw new ResolverException(Failure.UNAVAILABLE);
                byte[] bytes = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
                try {
                    if (bytes.length > MAX_RESPONSE_BYTES) throw new ResolverException(Failure.INVALID_RESPONSE);
                    JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
                    if (!parsed.isJsonObject()) throw new ResolverException(Failure.INVALID_RESPONSE);
                    return parsed.getAsJsonObject();
                } catch (RuntimeException e) {
                    throw new ResolverException(Failure.INVALID_RESPONSE);
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
            }
        } catch (ResolverException e) {
            throw e;
        } catch (javax.net.ssl.SSLException e) {
            throw new ResolverException(Failure.TLS_FAILURE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResolverException(Failure.UNAVAILABLE);
        } catch (IOException | RuntimeException e) {
            throw new ResolverException(Failure.UNAVAILABLE);
        }
    }

    @Override public synchronized void close() {
        Arrays.fill(roleId, '\0');
        if (secretId != null) Arrays.fill(secretId, '\0');
        secretId = null;
    }

    @Override public String toString() { return "OpenBaoCredentialResolver[endpoint=redacted]"; }
}
