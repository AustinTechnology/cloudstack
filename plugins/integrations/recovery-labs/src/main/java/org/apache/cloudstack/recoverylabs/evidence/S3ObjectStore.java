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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.cloudstack.utils.security.SSLUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpDelete;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.conn.ssl.NoopHostnameVerifier;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.util.EntityUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.utils.nio.TrustAllManager;

/**
 * The evidence bucket on Ceph RGW over path-style S3 with Signature V4, using the HTTP client the module already has (no AWS SDK in the module's
 * dependencies). The keys exist only in this object's memory and are never logged.
 */
public class S3ObjectStore implements ObjectStoreClient {
    private final String endpoint;
    private final String publicEndpoint;
    private final String region;
    private final String bucket;
    private final String accessKey;
    private final String secretKey;
    private final HttpClient http;

    public S3ObjectStore(String endpoint, String publicEndpoint, String region, String bucket, String accessKey, String secretKey, boolean validateSsl) {
        this.endpoint = StringUtils.removeEnd(endpoint.trim(), "/");
        this.publicEndpoint = StringUtils.isBlank(publicEndpoint) ? null : StringUtils.removeEnd(publicEndpoint.trim(), "/");
        this.region = StringUtils.defaultIfBlank(region, "us-east-1");
        this.bucket = bucket;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        RequestConfig config = RequestConfig.custom().setConnectTimeout(10000).setConnectionRequestTimeout(10000).setSocketTimeout(60000).build();
        HttpClientBuilder builder = HttpClientBuilder.create().setDefaultRequestConfig(config);
        if (!validateSsl) {
            try {
                SSLContext context = SSLUtils.getSSLContext();
                context.init(null, new X509TrustManager[]{new TrustAllManager()}, new SecureRandom());
                builder.setSSLSocketFactory(new SSLConnectionSocketFactory(context, NoopHostnameVerifier.INSTANCE));
            } catch (GeneralSecurityException e) {
                throw new CloudRuntimeException("Cannot build the TLS context for the evidence store: " + e.getMessage(), e);
            }
        }
        this.http = builder.build();
    }

    private static String hostHeader(URI u) {
        boolean dflt = u.getPort() < 0 || (u.getPort() == 443 && "https".equals(u.getScheme())) || (u.getPort() == 80 && "http".equals(u.getScheme()));
        return dflt ? u.getHost() : u.getHost() + ":" + u.getPort();
    }

    private String path(String key) {
        return "/" + SigV4.encode(bucket, false) + (key == null ? "" : "/" + SigV4.encode(key, true));
    }

    private static class Reply {
        int status;
        byte[] body;
        String etag;
    }

    private Reply call(HttpRequestBase req, String method, String key, Map<String, String> query, byte[] payload) {
        URI base = URI.create(endpoint);
        String canonicalPath = path(key);
        String canonicalQuery = SigV4.canonicalQuery(query);
        String stamp = SigV4.amzDate(Instant.now());
        String payloadHash = payload == null ? SigV4.EMPTY_SHA256 : SigV4.sha256Hex(payload);
        Map<String, String> signed = new TreeMap<>();
        signed.put("host", hostHeader(base));
        signed.put("x-amz-content-sha256", payloadHash);
        signed.put("x-amz-date", stamp);
        req.setURI(URI.create(endpoint + canonicalPath + (canonicalQuery.isEmpty() ? "" : "?" + canonicalQuery)));
        req.setHeader("x-amz-content-sha256", payloadHash);
        req.setHeader("x-amz-date", stamp);
        req.setHeader("Authorization", SigV4.authorization(method, canonicalPath, canonicalQuery, signed, payloadHash, accessKey, secretKey, region, "s3", stamp));
        try {
            HttpResponse r = http.execute(req);
            Reply out = new Reply();
            out.status = r.getStatusLine().getStatusCode();
            out.body = r.getEntity() == null ? new byte[0] : EntityUtils.toByteArray(r.getEntity());
            out.etag = r.getFirstHeader("ETag") == null ? null : StringUtils.strip(r.getFirstHeader("ETag").getValue(), "\"");
            return out;
        } catch (IOException e) {
            throw new CloudRuntimeException("Evidence store " + method + " failed: " + e.getMessage(), e);
        } finally {
            req.releaseConnection();
        }
    }

    private static String errorCode(byte[] body) {
        String s = new String(body, StandardCharsets.UTF_8);
        int a = s.indexOf("<Code>");
        int b = s.indexOf("</Code>");
        return a >= 0 && b > a ? s.substring(a + 6, b) : "";
    }

    private static CloudRuntimeException fail(String what, Reply r) {
        String code = errorCode(r.body);
        return new CloudRuntimeException("Evidence store " + what + " failed with HTTP " + r.status + (code.isEmpty() ? "" : " " + code));
    }

    @Override
    public String put(String key, byte[] data, String contentType) {
        HttpPut req = new HttpPut();
        ByteArrayEntity entity = new ByteArrayEntity(data);
        entity.setContentType(StringUtils.defaultIfBlank(contentType, "application/octet-stream"));
        req.setEntity(entity);
        Reply r = call(req, "PUT", key, new LinkedHashMap<>(), data);
        if (r.status < 200 || r.status >= 300) {
            throw fail("PUT", r);
        }
        return r.etag;
    }

    @Override
    public byte[] get(String key) {
        Reply r = call(new HttpGet(), "GET", key, new LinkedHashMap<>(), null);
        if (r.status == 404) {
            return null;
        }
        if (r.status < 200 || r.status >= 300) {
            throw fail("GET", r);
        }
        return r.body;
    }

    @Override
    public void deleteAllVersions(String key) {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("versions", "");
        q.put("prefix", key);
        Reply list = call(new HttpGet(), "GET", null, q, null);
        if (list.status < 200 || list.status >= 300) {
            throw fail("list versions", list);
        }
        List<String> versions = versionsOf(list.body, key);
        for (String versionId : versions) {
            Map<String, String> dq = new LinkedHashMap<>();
            dq.put("versionId", versionId);
            Reply d = call(new HttpDelete(), "DELETE", key, dq, null);
            if (d.status != 404 && (d.status < 200 || d.status >= 300)) {
                throw fail("DELETE", d);
            }
        }
        if (versions.isEmpty()) {
            // nothing listed (a store that does not list versions): a plain delete covers it, and where versioning is on it adds no data
            Reply d = call(new HttpDelete(), "DELETE", key, new LinkedHashMap<>(), null);
            if (d.status != 404 && (d.status < 200 || d.status >= 300)) {
                throw fail("DELETE", d);
            }
        }
        if (get(key) != null) {
            throw new CloudRuntimeException("Evidence store: " + key + " is still present after the delete");
        }
    }

    /** The versionIds (versions and delete markers) listed for exactly this key. */
    static List<String> versionsOf(byte[] xml, String key) {
        List<String> out = new ArrayList<>();
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder b = f.newDocumentBuilder();
            Document d = b.parse(new ByteArrayInputStream(xml));
            for (String tag : new String[] {"Version", "DeleteMarker"}) {
                NodeList nodes = d.getElementsByTagName(tag);
                for (int i = 0; i < nodes.getLength(); i++) {
                    Element e = (Element) nodes.item(i);
                    String k = text(e, "Key");
                    String v = text(e, "VersionId");
                    if (key.equals(k) && v != null) {
                        out.add(v);
                    }
                }
            }
        } catch (Exception e) {
            throw new CloudRuntimeException("Evidence store: cannot read the version list: " + e.getMessage(), e);
        }
        return out;
    }

    private static String text(Element e, String tag) {
        NodeList n = e.getElementsByTagName(tag);
        return n.getLength() == 0 ? null : n.item(0).getTextContent();
    }

    @Override
    public URI presignGet(String key, Duration ttl) {
        if (publicEndpoint == null) {
            return null;
        }
        URI base = URI.create(publicEndpoint);
        String canonicalPath = path(key);
        String query = SigV4.presignedQuery(hostHeader(base), canonicalPath, new LinkedHashMap<>(), accessKey, secretKey, region, ttl.getSeconds(),
                SigV4.amzDate(Instant.now()));
        return URI.create(publicEndpoint + canonicalPath + "?" + query);
    }

    @Override
    public void checkBucket() {
        Reply r = call(new HttpHead(), "HEAD", null, new LinkedHashMap<>(), null);
        if (r.status == 404) {
            throw new CloudRuntimeException("Evidence store: bucket " + bucket + " does not exist");
        }
        if (r.status == 403) {
            throw new CloudRuntimeException("Evidence store: the access key and secret key were refused for bucket " + bucket);
        }
        if (r.status < 200 || r.status >= 300) {
            throw new CloudRuntimeException("Evidence store: HEAD bucket failed with HTTP " + r.status);
        }
    }

    @Override
    public boolean hasPublicEndpoint() {
        return publicEndpoint != null;
    }
}
