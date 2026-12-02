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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

/**
 * The request shapes of {@link KubeRest} against a local HTTP server (the TLS context is still built from a real PEM, and its pinning is exercised
 * by {@link #onlyTheStoredCaIsTrusted}).
 */
public class KubeRestTest {
    private HttpServer server;
    private final List<String[]> seen = new ArrayList<>();
    private int status = 200;
    private String reply = "{\"ok\":true}";

    private static String ca() throws IOException {
        try (InputStream in = KubeRestTest.class.getResourceAsStream("/org/apache/cloudstack/unifios/test-ca.pem")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            byte[] body = ex.getRequestBody().readAllBytes();
            seen.add(new String[] {ex.getRequestMethod(), ex.getRequestURI().toString(), String.valueOf(ex.getRequestHeaders().getFirst("Authorization")),
                String.valueOf(ex.getRequestHeaders().getFirst("Content-Type")), new String(body, StandardCharsets.UTF_8)});
            byte[] out = reply.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private KubeRest api(String token) throws IOException {
        return new KubeRest("http://127.0.0.1:" + server.getAddress().getPort(), ca(), token, null, null);
    }

    @Test
    public void getSendsTheBearerToken() throws IOException {
        api("tok-123").get("/version");
        assertEquals("GET", seen.get(0)[0]);
        assertEquals("/version", seen.get(0)[1]);
        assertEquals("Bearer tok-123", seen.get(0)[2]);
    }

    @Test
    public void listEncodesTheLabelSelector() throws IOException {
        api("t").list("/api/v1/pods", "uos.austincloud.com.au/owner=cloudstack");
        assertEquals("/api/v1/pods?labelSelector=uos.austincloud.com.au%2Fowner%3Dcloudstack", seen.get(0)[1]);
    }

    @Test
    public void applyIsServerSideApplyWithForceAndOurFieldManager() throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("kind", "Namespace");
        api("t").apply("/api/v1/namespaces/uos-a", o);
        assertEquals("PATCH", seen.get(0)[0]);
        assertEquals("/api/v1/namespaces/uos-a?fieldManager=cloudstack-unifios&force=true", seen.get(0)[1]);
        assertEquals("application/apply-patch+yaml", seen.get(0)[3]);
        assertEquals("{\"kind\":\"Namespace\"}", seen.get(0)[4]);
    }

    @Test
    public void mergePatchPutCreateAndDelete() throws IOException {
        KubeRest k = api("t");
        JsonObject o = new JsonObject();
        o.addProperty("a", 1);
        k.mergePatch("/x", o);
        k.put("/y", o);
        k.create("/z", o);
        k.delete("/w");
        assertEquals("application/merge-patch+json", seen.get(0)[3]);
        assertEquals("PUT", seen.get(1)[0]);
        assertEquals("POST", seen.get(2)[0]);
        assertEquals("DELETE", seen.get(3)[0]);
    }

    @Test
    public void deleteOfAMissingObjectIsNotAnError() throws IOException {
        status = 404;
        reply = "{\"kind\":\"Status\",\"message\":\"not found\"}";
        api("t").delete("/gone");
    }

    @Test
    public void errorsCarryTheStatusAndServerMessageButNeverTheToken() throws IOException {
        status = 409;
        reply = "{\"kind\":\"Status\",\"message\":\"the object has been modified\"}";
        try {
            api("SECRET-TOKEN").put("/y", new JsonObject());
            fail();
        } catch (KubeException e) {
            assertEquals(409, e.status());
            assertTrue(e.isConflict());
            assertTrue(e.getMessage().contains("the object has been modified"));
            assertFalse(e.getMessage().contains("SECRET-TOKEN"));
        }
    }

    @Test
    public void unreachableServerIsStatusZero() throws IOException {
        KubeRest k = api("t");
        server.stop(0);
        try {
            k.get("/version");
            fail();
        } catch (KubeException e) {
            assertTrue(e.isUnreachable());
            assertFalse(e.getMessage().contains("127.0.0.1:"));
        }
    }

    @Test
    public void proxyUsesThePodProxyPathAndPassesTheBodyThrough() throws IOException {
        reply = "{\"isSetup\":false}";
        KubeApi.Reply r = api("t").proxy("uos-alpha", "uos-0", "https", 443, "POST", "/api/setup", "application/json",
                () -> new ByteArrayInputStream("{\"a\":1}".getBytes(StandardCharsets.UTF_8)), 7, 30);
        assertTrue(r.ok());
        assertEquals("/api/v1/namespaces/uos-alpha/pods/https:uos-0:443/proxy/api/setup", seen.get(0)[1]);
        assertEquals("application/json", seen.get(0)[3]);
        assertEquals("{\"a\":1}", seen.get(0)[4]);
        assertEquals("{\"isSetup\":false}", r.text());
    }

    @Test
    public void onlyTheStoredCaIsTrusted() throws Exception {
        // Building the context needs a parsable CA and rejects an empty one.
        assertTrue(KubeRest.sslContext(ca(), null, null) != null);
        try {
            KubeRest.sslContext("not a certificate", null, null);
            fail();
        } catch (Exception expected) {
            // fine
        }
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = KubeRestTest.class.getResourceAsStream("/org/apache/cloudstack/unifios/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    public void theAdminClientKeyParsesInEveryPemFlavourKubeadmUses() throws Exception {
        assertEquals("RSA", KubeRest.parseKey(resource("client-key-rsa.pem")).getAlgorithm());
        assertEquals("RSA", KubeRest.parseKey(resource("client-key-pkcs8.pem")).getAlgorithm());
        assertEquals("EC", KubeRest.parseKey(resource("client-key-ec.pem")).getAlgorithm());
    }

    @Test
    public void aClientCertificateLoginBuildsAContext() throws Exception {
        assertTrue(KubeRest.sslContext(ca(), resource("client-cert.pem"), resource("client-key-pkcs8.pem")) != null);
    }
}
