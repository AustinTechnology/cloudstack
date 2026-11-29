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
package org.apache.cloudstack.halopsa.core.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.function.Predicate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Verification half of the inbound Halo webhook (DESIGN section 5.3). <b>Skeleton only in v1</b>: polling is the inbound path (P7) and no
 * HTTP endpoint is registered, because the unauthenticated-API route ({@code PluggableAPIAuthenticator}) and the Cloudflare rule are unproven.
 * When enabled later, the handler runs these checks in order and then only stores a <em>hint</em> (entity type + id) that triggers
 * {@code SyncScheduler.runNow(stream)}, so a forged or replayed body can never change state.
 *
 * <p>Order: Basic auth (Halo auth type 1, in use today) or HMAC-SHA256 of the raw body (type 3); the {@code x-halo-date} timestamp within
 * +/-300 s when signed; the body's SHA-256 not seen in the last 24 h (the {@code halo_webhook_receipt} table).</p>
 */
public final class WebhookVerifier {
    public enum Result { OK, BAD_AUTH, STALE, REPLAY }

    public static final Duration MAX_SKEW = Duration.ofSeconds(300);

    private WebhookVerifier() {
    }

    /**
     * @param headers   request headers with lower-case names
     * @param secret    {@code user:password} for Basic auth, or the shared HMAC key
     * @param hmac      true for HMAC mode ({@code x-halo-signature} = hex or base64 of HMAC-SHA256(body)), false for Basic
     * @param seenBefore answers whether a body hash was already received in the replay window
     */
    public static Result verify(Map<String, String> headers, byte[] body, String secret, boolean hmac, Instant now, Predicate<String> seenBefore) {
        if (secret == null || secret.isEmpty()) {
            return Result.BAD_AUTH;
        }
        if (hmac) {
            String sig = headers.get("x-halo-signature");
            if (sig == null || !constantTimeEquals(hex(hmacSha256(secret, body)), sig.trim().toLowerCase())
                    && !constantTimeEquals(Base64.getEncoder().encodeToString(hmacSha256(secret, body)), sig.trim())) {
                return Result.BAD_AUTH;
            }
            String date = headers.get("x-halo-date");
            Instant at = date == null ? null : parse(date);
            if (at == null || Duration.between(at, now).abs().compareTo(MAX_SKEW) > 0) {
                return Result.STALE;
            }
        } else {
            String auth = headers.get("authorization");
            String expected = "Basic " + Base64.getEncoder().encodeToString(secret.getBytes(StandardCharsets.UTF_8));
            if (auth == null || !constantTimeEquals(expected, auth)) {
                return Result.BAD_AUTH;
            }
        }
        return seenBefore.test(sha256Hex(body)) ? Result.REPLAY : Result.OK;
    }

    private static Instant parse(String s) {
        try {
            return Instant.parse(s.trim());
        } catch (java.time.format.DateTimeParseException e) {
            try {
                return java.time.OffsetDateTime.parse(s.trim()).toInstant();
            } catch (java.time.format.DateTimeParseException e2) {
                return null;
            }
        }
    }

    public static byte[] hmacSha256(String key, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256Hex(byte[] body) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] d) {
        StringBuilder b = new StringBuilder();
        for (byte x : d) {
            b.append(String.format("%02x", x));
        }
        return b.toString();
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
