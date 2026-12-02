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
package org.apache.cloudstack.unifios.cluster;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the three PEM blocks and the server out of a CKS admin kubeconfig. It runs in memory at registration and keeps nothing. */
public final class KubeconfigReader {
    public final String server;
    public final String caPem;
    public final String clientCertPem;
    public final String clientKeyPem;

    private KubeconfigReader(String server, String ca, String cert, String key) {
        this.server = server;
        this.caPem = ca;
        this.clientCertPem = cert;
        this.clientKeyPem = key;
    }

    /** @param yaml the decoded kubeconfig text */
    public static KubeconfigReader parse(String yaml) {
        String ca = decoded(yaml, "certificate-authority-data");
        String cert = decoded(yaml, "client-certificate-data");
        String key = decoded(yaml, "client-key-data");
        Matcher m = Pattern.compile("(?m)^\\s*server:\\s*(\\S+)\\s*$").matcher(yaml);
        String server = m.find() ? m.group(1) : null;
        if (ca == null || cert == null || key == null) {
            throw new IllegalArgumentException("The cluster kubeconfig has no client certificate login");
        }
        return new KubeconfigReader(server, ca, cert, key);
    }

    private static String decoded(String yaml, String field) {
        Matcher m = Pattern.compile("(?m)^\\s*" + Pattern.quote(field) + ":\\s*(\\S+)\\s*$").matcher(yaml);
        if (!m.find()) {
            return null;
        }
        return new String(Base64.getDecoder().decode(m.group(1)), StandardCharsets.UTF_8);
    }

    /** The CKS detail {@code kubeConfigData} is the base64 of the kubeconfig text. */
    public static String fromDetail(String detailValue) {
        return new String(Base64.getDecoder().decode(detailValue.trim()), StandardCharsets.UTF_8);
    }
}
