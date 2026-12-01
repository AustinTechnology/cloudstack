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
package org.apache.cloudstack.voice.yeastar;

/** How to reach one PBX. The secret is held in memory only for the session and is never printed. */
public class YeastarConnection {
    public final String baseUrl;
    public final String clientId;
    private final String clientSecret;
    /** SHA-256 (hex) of the PBX's TLS certificate. PSE ships a self-signed cert, so this is the trust anchor; null uses the normal CA store. */
    public final String tlsSha256;

    public YeastarConnection(String baseUrl, String clientId, String clientSecret, String tlsSha256) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.tlsSha256 = tlsSha256;
    }

    String secret() {
        return clientSecret;
    }

    @Override
    public String toString() {
        return "YeastarConnection[" + baseUrl + "]";
    }
}
