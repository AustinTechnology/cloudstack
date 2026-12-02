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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** AWS Signature Version 4 for S3 (Ceph RGW speaks it). Pure functions, so they are tested against the worked examples in the AWS documentation. */
public final class SigV4 {
    public static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    public static final String UNSIGNED = "UNSIGNED-PAYLOAD";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private SigV4() {
    }

    public static String amzDate(Instant t) {
        return STAMP.format(t);
    }

    /** RFC 3986 encoding as AWS wants it: unreserved characters stay, everything else is %XX, and {@code /} stays when {@code keepSlash}. */
    public static String encode(String s, boolean keepSlash) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append(c);
            } else if (c == '/' && keepSlash) {
                sb.append(c);
            } else {
                sb.append('%').append(String.format("%02X", b & 0xff));
            }
        }
        return sb.toString();
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }

    public static String sha256Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return m.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] signingKey(String secret, String day, String region, String service) {
        byte[] k = hmac(("AWS4" + secret).getBytes(StandardCharsets.UTF_8), day);
        k = hmac(k, region);
        k = hmac(k, service);
        return hmac(k, "aws4_request");
    }

    /** Query parameters sorted by encoded name, as the canonical request needs them. Values are encoded here. */
    public static String canonicalQuery(Map<String, String> params) {
        TreeMap<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> e : params.entrySet()) {
            sorted.put(encode(e.getKey(), false), encode(e.getValue() == null ? "" : e.getValue(), false));
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            parts.add(e.getKey() + "=" + e.getValue());
        }
        return String.join("&", parts);
    }

    private static String sign(String method, String canonicalPath, String canonicalQuery, Map<String, String> signedHeaders, String payloadHash, String secret,
            String region, String service, String stamp) {
        TreeMap<String, String> h = new TreeMap<>(signedHeaders);
        StringBuilder canonicalHeaders = new StringBuilder();
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, String> e : h.entrySet()) {
            canonicalHeaders.append(e.getKey()).append(':').append(e.getValue().trim()).append('\n');
            names.add(e.getKey());
        }
        String signed = String.join(";", names);
        String canonical = method + "\n" + canonicalPath + "\n" + canonicalQuery + "\n" + canonicalHeaders + "\n" + signed + "\n" + payloadHash;
        String day = stamp.substring(0, 8);
        String scope = day + "/" + region + "/" + service + "/aws4_request";
        String toSign = "AWS4-HMAC-SHA256\n" + stamp + "\n" + scope + "\n" + sha256Hex(canonical.getBytes(StandardCharsets.UTF_8));
        return hex(hmac(signingKey(secret, day, region, service), toSign));
    }

    /**
     * The {@code Authorization} header value of a request.
     *
     * @param headers every header that is signed, lower-case names ({@code host}, {@code x-amz-content-sha256}, {@code x-amz-date}, ...)
     */
    public static String authorization(String method, String canonicalPath, String canonicalQuery, Map<String, String> headers, String payloadHash,
            String accessKey, String secret, String region, String service, String stamp) {
        String signature = sign(method, canonicalPath, canonicalQuery, headers, payloadHash, secret, region, service, stamp);
        List<String> names = new ArrayList<>(new TreeMap<>(headers).keySet());
        Collections.sort(names);
        return "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + stamp.substring(0, 8) + "/" + region + "/" + service + "/aws4_request, SignedHeaders="
                + String.join(";", names) + ", Signature=" + signature;
    }

    /** The query string (without the leading {@code ?}) of a presigned GET, {@code host} being the only signed header. */
    public static String presignedQuery(String host, String canonicalPath, Map<String, String> extraQuery, String accessKey, String secret, String region,
            long expiresSeconds, String stamp) {
        String day = stamp.substring(0, 8);
        Map<String, String> q = new TreeMap<>(extraQuery);
        q.put("X-Amz-Algorithm", "AWS4-HMAC-SHA256");
        q.put("X-Amz-Credential", accessKey + "/" + day + "/" + region + "/s3/aws4_request");
        q.put("X-Amz-Date", stamp);
        q.put("X-Amz-Expires", Long.toString(expiresSeconds));
        q.put("X-Amz-SignedHeaders", "host");
        String canonicalQuery = canonicalQuery(q);
        Map<String, String> headers = new TreeMap<>();
        headers.put("host", host);
        String signature = sign("GET", canonicalPath, canonicalQuery, headers, UNSIGNED, secret, region, "s3", stamp);
        return canonicalQuery + "&X-Amz-Signature=" + signature;
    }
}
