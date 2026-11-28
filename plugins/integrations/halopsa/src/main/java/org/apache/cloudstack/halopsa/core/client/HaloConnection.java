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
package org.apache.cloudstack.halopsa.core.client;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Everything needed to call one Halo tenant. The secret is plain here (decrypted by the provider store) and never logged. */
public class HaloConnection {
    private final String baseUrl;
    private final String authUrl;
    private final String tenant;
    private final String clientId;
    private final String clientSecret;
    private final String scope;

    public HaloConnection(String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope) {
        this.baseUrl = trimSlash(baseUrl);
        this.authUrl = trimSlash(authUrl == null || authUrl.isEmpty() ? baseUrl + "/auth" : authUrl);
        this.tenant = tenant;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.scope = scope == null || scope.isEmpty() ? "all" : scope;
    }

    private static String trimSlash(String s) {
        String r = s;
        while (r != null && r.endsWith("/")) {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getAuthUrl() {
        return authUrl;
    }

    public String getTenant() {
        return tenant;
    }

    public String getClientId() {
        return clientId;
    }

    String getClientSecret() {
        return clientSecret;
    }

    public String getScope() {
        return scope;
    }

    /** Token cache key: (auth url, tenant, client id, sha256 of the secret), so an unsaved provider tested at registration shares a token with the saved row. */
    public String tokenKey() {
        return authUrl + "|" + (tenant == null ? "" : tenant) + "|" + clientId + "|" + sha256(clientSecret);
    }

    private static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) {
                b.append(String.format("%02x", x));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String toString() {
        return "HaloConnection{" + baseUrl + ", client=" + clientId + "}";
    }
}
