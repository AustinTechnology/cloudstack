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
package org.apache.cloudstack.voice.pbx;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import javax.inject.Inject;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import org.apache.cloudstack.voice.spi.PbxDirectory;
import org.apache.cloudstack.voice.yeastar.PinnedTls;
import org.apache.cloudstack.voice.yeastar.YeastarConnection;
import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The production {@link PseGateway}. {@link #fingerprint} is the one place that handshakes without a pin: it only reads the leaf certificate
 * of a PBX this server just deployed (trust on first use) and sends nothing over the connection.
 */
public class YeastarPseGateway implements PseGateway {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int TIMEOUT_MS = 8000;
    @Inject
    private PbxDirectory directory;

    @Override
    public String fingerprint(String host, int port) throws IOException {
        final AtomicReference<X509Certificate> leaf = new AtomicReference<>();
        X509TrustManager recorder = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
                leaf.set(chain[0]);
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[] {recorder}, null);
            try (SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket()) {
                s.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
                s.setSoTimeout(TIMEOUT_MS);
                s.startHandshake();
            }
            if (leaf.get() == null) {
                throw new IOException("The PBX presented no certificate");
            }
            return PinnedTls.sha256(leaf.get());
        } catch (GeneralSecurityException e) {
            throw new IOException("TLS handshake with " + host + ":" + port + " failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean answers(String host, int port, String tlsSha256) {
        try (SSLSocket s = (SSLSocket) PinnedTls.context(tlsSha256).getSocketFactory().createSocket()) {
            s.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            s.startHandshake();
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Override
    public InitialSetup initialSetup(String baseUrl, String tlsSha256, String adminEmail, String adminPassword, String activationCode, String timezone) {
        ObjectNode body = MAPPER.createObjectNode();
        body.putObject("activation").put("code", activationCode);
        ObjectNode admin = body.putObject("administrator");
        admin.put("username", "admin");
        String b64 = Base64.getEncoder().encodeToString(adminPassword.getBytes(StandardCharsets.UTF_8));
        admin.put("new_password", b64);
        admin.put("confirm_password", b64);
        admin.put("email", adminEmail);
        admin.put("enable_event_notify", 0);
        ObjectNode when = body.putObject("date_and_time");
        when.put("timezone", timezone);
        when.put("date_format", "dd/mm/yyyy");
        when.put("time_format", "24-hour");
        ObjectNode loc = body.putObject("localization");
        loc.put("system_prompt_language", "sound-en");
        loc.put("email_language", "en");
        // no "network" block: a cloud-hosted PSE becomes unreachable if the wizard rewrites its network (Yeastar developer guide)
        body.put("reboot", true);
        YeastarSession s = new YeastarSession(new YeastarConnection(baseUrl, "", "", tlsSha256));
        JsonNode r = s.postNoToken("wizard/initial_setup", body);
        InitialSetup out = new InitialSetup();
        out.clientId = r.path("api_client_id").asText(null);
        String secret = r.path("api_client_secret").asText(null);
        if (out.clientId == null || secret == null) {
            throw new YeastarException("initial_setup answered without API credentials");
        }
        out.clientSecret = new String(Base64.getDecoder().decode(secret), StandardCharsets.UTF_8);
        out.activationStatus = r.path("activation_status").asText(null);
        out.expiration = r.path("expiration_date").asText(null);
        out.licenseType = r.path("license_type").asText(null);
        return out;
    }

    @Override
    public PseApi api(long pbxId) {
        return new YeastarPseApi(directory.get(pbxId));
    }

    /** Host and port of a PBX base URL such as {@code https://203.0.113.5:8088}. */
    public static String[] hostPort(String baseUrl) {
        URI u = URI.create(baseUrl);
        return new String[] {u.getHost(), String.valueOf(u.getPort() > 0 ? u.getPort() : 443)};
    }
}
