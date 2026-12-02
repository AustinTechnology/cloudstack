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
package org.apache.cloudstack.unifios.kube;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * A small Kubernetes REST client over the JDK {@link HttpClient} and gson (DESIGN 1.1, 3.1). It trusts only the stored CA and verifies the host name
 * (an IP SAN for a CKS endpoint). It authenticates with a bearer token, or, once at registration, with the admin client certificate. No secret is
 * ever put in an exception message or a log line.
 */
public class KubeRest implements KubeApi {
    public static final String FIELD_MANAGER = "cloudstack-unifios";
    private static final Duration CONNECT = Duration.ofSeconds(10);
    private static final int READ_SECONDS = 30;

    private final String base;
    private final String token;
    private final HttpClient http;

    /**
     * @param apiUrl for example {@code https://103.153.30.212:6443}
     * @param caPem the cluster CA, PEM
     * @param bearerToken a ServiceAccount token, or null when a client certificate is used
     * @param clientCertPem client certificate PEM, or null
     * @param clientKeyPem client private key PEM, or null
     */
    public KubeRest(String apiUrl, String caPem, String bearerToken, String clientCertPem, String clientKeyPem) {
        this.base = apiUrl.endsWith("/") ? apiUrl.substring(0, apiUrl.length() - 1) : apiUrl;
        this.token = bearerToken;
        try {
            this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT)
                    .sslContext(sslContext(caPem, clientCertPem, clientKeyPem)).sslParameters(verifying()).build();
        } catch (Exception e) {
            throw new KubeException("Cannot build the Kubernetes client: " + e.getClass().getSimpleName(), e);
        }
    }

    private static SSLParameters verifying() {
        SSLParameters p = new SSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS");
        return p;
    }

    static SSLContext sslContext(String caPem, String clientCertPem, String clientKeyPem) throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        Collection<? extends Certificate> cas = cf.generateCertificates(new ByteArrayInputStream(caPem.getBytes(StandardCharsets.UTF_8)));
        if (cas.isEmpty()) {
            throw new IllegalArgumentException("No CA certificate in the PEM");
        }
        KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null, null);
        int i = 0;
        for (Certificate c : cas) {
            trust.setCertificateEntry("ca" + i++, c);
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trust);
        KeyManagerFactory kmf = null;
        if (clientCertPem != null && clientKeyPem != null) {
            List<Certificate> chain = new ArrayList<>(cf.generateCertificates(new ByteArrayInputStream(clientCertPem.getBytes(StandardCharsets.UTF_8))));
            PrivateKey key = parseKey(clientKeyPem);
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(null, null);
            char[] pw = new char[0];
            ks.setKeyEntry("client", key, pw, chain.toArray(new Certificate[0]));
            kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, pw);
        }
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf == null ? null : kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return ctx;
    }

    /** Parses an RSA, EC or PKCS#8 private key PEM with BouncyCastle (needed once, at registration). */
    static PrivateKey parseKey(String pem) throws IOException {
        try (PEMParser parser = new PEMParser(new StringReader(pem))) {
            Object o = parser.readObject();
            JcaPEMKeyConverter conv = new JcaPEMKeyConverter();
            if (o instanceof PEMKeyPair) {
                return conv.getKeyPair((PEMKeyPair) o).getPrivate();
            }
            if (o instanceof PrivateKeyInfo) {
                return conv.getPrivateKey((PrivateKeyInfo) o);
            }
            throw new IOException("Unsupported private key PEM");
        }
    }

    // ------------------------------------------------------------------ plain calls

    @Override
    public JsonObject get(String path) {
        return json(send("GET", path, null, null, READ_SECONDS));
    }

    @Override
    public JsonObject list(String path, String labelSelector) {
        String p = labelSelector == null ? path : path + (path.contains("?") ? "&" : "?") + "labelSelector=" + URLEncoder.encode(labelSelector, StandardCharsets.UTF_8);
        return json(send("GET", p, null, null, READ_SECONDS));
    }

    @Override
    public JsonObject create(String path, JsonObject body) {
        return json(send("POST", path, "application/json", body.toString(), READ_SECONDS));
    }

    @Override
    public JsonObject apply(String path, JsonObject body) {
        String p = path + (path.contains("?") ? "&" : "?") + "fieldManager=" + FIELD_MANAGER + "&force=true";
        return json(send("PATCH", p, "application/apply-patch+yaml", body.toString(), READ_SECONDS));
    }

    @Override
    public JsonObject put(String path, JsonObject body) {
        return json(send("PUT", path, "application/json", body.toString(), READ_SECONDS));
    }

    @Override
    public JsonObject mergePatch(String path, JsonObject patch) {
        return json(send("PATCH", path, "application/merge-patch+json", patch.toString(), READ_SECONDS));
    }

    @Override
    public void delete(String path) {
        try {
            send("DELETE", path, null, null, READ_SECONDS);
        } catch (KubeException e) {
            if (!e.isNotFound()) {
                throw e;
            }
        }
    }

    @Override
    public Reply proxy(String namespace, String pod, String scheme, int port, String method, String path, String contentType, Supplier<InputStream> body,
            long bodyLength, int readTimeoutSeconds) {
        String p = path.startsWith("/") ? path.substring(1) : path;
        String url = "/api/v1/namespaces/" + namespace + "/pods/" + scheme + ":" + pod + ":" + port + "/proxy/" + p;
        HttpRequest.BodyPublisher pub = body == null ? HttpRequest.BodyPublishers.noBody()
                : bodyLength >= 0 ? HttpRequest.BodyPublishers.fromPublisher(HttpRequest.BodyPublishers.ofInputStream(body), bodyLength)
                        : HttpRequest.BodyPublishers.ofInputStream(body);
        HttpRequest.Builder b = request(url, readTimeoutSeconds).method(method, pub);
        if (contentType != null) {
            b.header("Content-Type", contentType);
        }
        return raw(b.build());
    }

    // ------------------------------------------------------------------ plumbing

    private HttpRequest.Builder request(String path, int readSeconds) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(readSeconds)).header("Accept", "application/json");
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return b;
    }

    private Reply send(String method, String path, String contentType, String body, int readSeconds) {
        HttpRequest.Builder b = request(path, readSeconds);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) {
            b.header("Content-Type", contentType);
        }
        Reply r = raw(b.build());
        if (!r.ok()) {
            throw new KubeException(r.status, method + " " + shorten(path) + " failed with HTTP " + r.status + status(r));
        }
        return r;
    }

    private Reply raw(HttpRequest req) {
        try {
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            return new Reply(res.statusCode(), res.body(), res.headers().firstValue("Content-Type").orElse(null));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KubeException("Interrupted calling the Kubernetes API", e);
        } catch (IOException e) {
            throw new KubeException("Cannot reach the Kubernetes API: " + e.getClass().getSimpleName(), e);
        }
    }

    /** The Status.message of a Kubernetes error body, when there is one. Server messages carry object names, never tokens. */
    private static String status(Reply r) {
        try {
            JsonObject o = JsonParser.parseString(r.text()).getAsJsonObject();
            return o.has("message") ? ": " + o.get("message").getAsString() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static String shorten(String path) {
        int q = path.indexOf('?');
        return q < 0 ? path : path.substring(0, q);
    }

    private static JsonObject json(Reply r) {
        if (r.body == null || r.body.length == 0) {
            return new JsonObject();
        }
        return JsonParser.parseString(r.text()).getAsJsonObject();
    }
}
