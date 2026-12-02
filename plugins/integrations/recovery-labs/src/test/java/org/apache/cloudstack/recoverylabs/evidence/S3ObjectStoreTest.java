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
package org.apache.cloudstack.recoverylabs.evidence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * {@link S3ObjectStore} against an in-process S3 that verifies every Signature V4 header and presigned query from the bytes it receives (the Host header
 * with its port, the path as sent, the payload hash), keeps versions and delete markers, and lists versions as RGW does. It proves the HTTP framing,
 * not RGW itself.
 */
public class S3ObjectStoreTest {
    private static final String ACCESS = "AKIAFAKEFAKEFAKE0000";
    private static final String SECRET = "fakeSecretKeyForTheInProcessServerOnly0000";
    private static final String BUCKET = "recoverylabs-evidence";

    private HttpServer server;
    private String base;
    private final Map<String, List<String[]>> versions = new LinkedHashMap<>();   // key -> [versionId, "marker"|"data"]
    private final Map<String, byte[]> bodies = new LinkedHashMap<>();             // key|versionId -> body
    private int seq;
    private final List<String> requests = new ArrayList<>();

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private S3ObjectStore store(String secret) {
        return new S3ObjectStore(base, base, "us-east-1", BUCKET, ACCESS, secret, true);
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        in.transferTo(o);
        return o.toByteArray();
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> q = new TreeMap<>();
        if (raw != null) {
            for (String p : raw.split("&")) {
                int i = p.indexOf('=');
                String k = URLDecoder.decode(i < 0 ? p : p.substring(0, i), StandardCharsets.UTF_8);
                String v = i < 0 ? "" : URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
                q.put(k, v);
            }
        }
        return q;
    }

    private boolean authentic(HttpExchange x, byte[] body) {
        String rawPath = x.getRequestURI().getRawPath();
        Map<String, String> q = query(x.getRequestURI().getRawQuery());
        String host = x.getRequestHeaders().getFirst("Host");
        if (q.containsKey("X-Amz-Signature")) {
            String sig = q.remove("X-Amz-Signature");
            String stamp = q.get("X-Amz-Date");
            String expect = SigV4.presignedQuery(host, rawPath, stripAuth(q), ACCESS, SECRET, "us-east-1", Long.parseLong(q.get("X-Amz-Expires")), stamp);
            return expect.endsWith("X-Amz-Signature=" + sig);
        }
        String auth = x.getRequestHeaders().getFirst("Authorization");
        if (auth == null) {
            return false;
        }
        String stamp = x.getRequestHeaders().getFirst("x-amz-date");
        String payload = x.getRequestHeaders().getFirst("x-amz-content-sha256");
        if (!SigV4.sha256Hex(body).equals(payload) && !SigV4.UNSIGNED.equals(payload)) {
            return false;
        }
        Map<String, String> signed = new TreeMap<>();
        signed.put("host", host);
        signed.put("x-amz-content-sha256", payload);
        signed.put("x-amz-date", stamp);
        String expect = SigV4.authorization(x.getRequestMethod(), rawPath, SigV4.canonicalQuery(q), signed, payload, ACCESS, SECRET, "us-east-1", "s3", stamp);
        return expect.equals(auth);
    }

    private static Map<String, String> stripAuth(Map<String, String> q) {
        Map<String, String> m = new TreeMap<>(q);
        for (String k : new String[] {"X-Amz-Algorithm", "X-Amz-Credential", "X-Amz-Date", "X-Amz-Expires", "X-Amz-SignedHeaders"}) {
            m.remove(k);
        }
        return m;
    }

    private void reply(HttpExchange x, int status, byte[] body, String etag) throws IOException {
        if (etag != null) {
            x.getResponseHeaders().add("ETag", "\"" + etag + "\"");
        }
        x.sendResponseHeaders(status, body.length == 0 || "HEAD".equals(x.getRequestMethod()) ? -1 : body.length);
        if (body.length > 0 && !"HEAD".equals(x.getRequestMethod())) {
            x.getResponseBody().write(body);
        }
        x.close();
    }

    private void handle(HttpExchange x) throws IOException {
        byte[] body = read(x.getRequestBody());
        requests.add(x.getRequestMethod() + " " + x.getRequestURI().getRawPath() + (x.getRequestURI().getRawQuery() == null ? "" : "?" + x.getRequestURI().getRawQuery()));
        if (!authentic(x, body)) {
            reply(x, 403, "<Error><Code>SignatureDoesNotMatch</Code></Error>".getBytes(StandardCharsets.UTF_8), null);
            return;
        }
        String path = URLDecoder.decode(x.getRequestURI().getRawPath(), StandardCharsets.UTF_8);
        Map<String, String> q = query(x.getRequestURI().getRawQuery());
        String prefix = "/" + BUCKET;
        if (!path.startsWith(prefix)) {
            reply(x, 404, "<Error><Code>NoSuchBucket</Code></Error>".getBytes(StandardCharsets.UTF_8), null);
            return;
        }
        String key = path.length() > prefix.length() + 1 ? path.substring(prefix.length() + 1) : null;
        String m = x.getRequestMethod();
        if (key == null && "HEAD".equals(m)) {
            reply(x, 200, new byte[0], null);
        } else if (key == null && q.containsKey("versions")) {
            StringBuilder xml = new StringBuilder("<ListVersionsResult>");
            for (Map.Entry<String, List<String[]>> e : versions.entrySet()) {
                if (e.getKey().startsWith(q.getOrDefault("prefix", ""))) {
                    for (String[] v : e.getValue()) {
                        String tag = "marker".equals(v[1]) ? "DeleteMarker" : "Version";
                        xml.append("<").append(tag).append("><Key>").append(e.getKey()).append("</Key><VersionId>").append(v[0]).append("</VersionId></").append(tag).append(">");
                    }
                }
            }
            reply(x, 200, xml.append("</ListVersionsResult>").toString().getBytes(StandardCharsets.UTF_8), null);
        } else if ("PUT".equals(m)) {
            String id = "v" + (++seq);
            versions.computeIfAbsent(key, k -> new ArrayList<>()).add(new String[] {id, "data"});
            bodies.put(key + "|" + id, body);
            try {
                reply(x, 200, new byte[0], SigV4.hex(MessageDigest.getInstance("MD5").digest(body)));
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        } else if ("GET".equals(m)) {
            List<String[]> vs = versions.get(key);
            if (vs == null || vs.isEmpty() || "marker".equals(vs.get(vs.size() - 1)[1])) {
                reply(x, 404, "<Error><Code>NoSuchKey</Code></Error>".getBytes(StandardCharsets.UTF_8), null);
            } else {
                reply(x, 200, bodies.get(key + "|" + vs.get(vs.size() - 1)[0]), null);
            }
        } else if ("DELETE".equals(m)) {
            List<String[]> vs = versions.computeIfAbsent(key, k -> new ArrayList<>());
            if (q.containsKey("versionId")) {
                vs.removeIf(v -> v[0].equals(q.get("versionId")));
            } else {
                vs.add(new String[] {"v" + (++seq), "marker"});
            }
            reply(x, 204, new byte[0], null);
        } else {
            reply(x, 400, new byte[0], null);
        }
    }

    @Test
    public void putGetRoundTripSignsWhatItSendsIncludingThePortAndOddKeys() {
        S3ObjectStore s = store(SECRET);
        String key = "runs/dom-1/run 1/web 01/file-01-h\u00e9llo+x.txt";
        byte[] data = "proof of restore".getBytes(StandardCharsets.UTF_8);
        String etag = s.put(key, data, "text/plain");
        assertEquals(SigV4.hex(md5(data)), etag);
        assertEquals("proof of restore", new String(s.get(key), StandardCharsets.UTF_8));
        assertNull(s.get("runs/dom-1/absent"));
    }

    @Test
    public void aWrongSecretIsRefusedWithTheStoresErrorCodeNotItsBody() {
        try {
            store("not-the-secret").put("k", new byte[] {1}, "x");
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("403") && e.getMessage().contains("SignatureDoesNotMatch"));
        }
        try {
            store("not-the-secret").checkBucket();
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("refused"));
        }
    }

    @Test
    public void checkBucketAcceptsTheRightKeysAndReportsAMissingBucket() {
        store(SECRET).checkBucket();
        S3ObjectStore other = new S3ObjectStore(base, null, "us-east-1", "no-such-bucket", ACCESS, SECRET, true);
        try {
            other.checkBucket();
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("403") || e.getMessage().contains("does not exist") || e.getMessage().contains("refused"));
        }
    }

    @Test
    public void deleteAllVersionsRemovesEveryVersionAndLeavesNoMarkerBehind() {
        S3ObjectStore s = store(SECRET);
        s.put("a/b.txt", "one".getBytes(StandardCharsets.UTF_8), "text/plain");
        s.put("a/b.txt", "two".getBytes(StandardCharsets.UTF_8), "text/plain");
        s.put("a/b.txt.bak", "other".getBytes(StandardCharsets.UTF_8), "text/plain");
        versions.get("a/b.txt").add(new String[] {"vmark", "marker"});
        s.deleteAllVersions("a/b.txt");
        assertTrue("every version and the delete marker went", versions.get("a/b.txt").isEmpty());
        assertNull(s.get("a/b.txt"));
        assertEquals("a key that only shares the prefix is untouched", "other", new String(s.get("a/b.txt.bak"), StandardCharsets.UTF_8));
        assertTrue(requests.toString(), requests.stream().noneMatch(r -> r.startsWith("DELETE") && !r.contains("versionId")));
        s.deleteAllVersions("a/never-existed.txt"); // nothing there is success
    }

    @Test
    public void aPresignedUrlVerifiesOnTheServerAndATamperedOneDoesNot() throws Exception {
        S3ObjectStore s = store(SECRET);
        s.put("reports/dom/r 1.html", "<html/>".getBytes(StandardCharsets.UTF_8), "text/html");
        URI url = s.presignGet("reports/dom/r 1.html", Duration.ofMinutes(10));
        assertNotNull(url);
        assertTrue(url.toString(), url.toString().contains("X-Amz-Expires=600") && url.toString().contains("X-Amz-Signature="));
        HttpURLConnection ok = (HttpURLConnection) url.toURL().openConnection();
        assertEquals(200, ok.getResponseCode());
        assertEquals("<html/>", new String(read(ok.getInputStream()), StandardCharsets.UTF_8));
        HttpURLConnection bad = (HttpURLConnection) new URI(url.toString().replace("X-Amz-Expires=600", "X-Amz-Expires=6000")).toURL().openConnection();
        assertEquals(403, bad.getResponseCode());
        assertNull("no public endpoint, no presign", new S3ObjectStore(base, "", "us-east-1", BUCKET, ACCESS, SECRET, true).presignGet("k", Duration.ofMinutes(1)));
    }

    private static byte[] md5(byte[] d) {
        try {
            return MessageDigest.getInstance("MD5").digest(d);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
