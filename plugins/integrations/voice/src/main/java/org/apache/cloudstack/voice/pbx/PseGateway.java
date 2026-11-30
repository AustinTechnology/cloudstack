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

/** Everything the setup flow needs from a PSE that is not a token call: first-boot reachability, the certificate pin and the tokenless wizard. */
public interface PseGateway {
    /** What {@code wizard/initial_setup} returned. The secret is already Base64-decoded. */
    class InitialSetup {
        public String clientId;
        public String clientSecret;
        public String activationStatus;
        public String expiration;
        public String licenseType;
    }

    /** The SHA-256 (hex) of the certificate the PBX presents on {@code host:port}; throws while the port does not answer. */
    String fingerprint(String host, int port) throws IOException;

    /** True when a TLS handshake with the pinned certificate succeeds. */
    boolean answers(String host, int port, String tlsSha256);

    /** {@code POST wizard/initial_setup}: no token, so it works only on an uninitialised PBX. Throws a {@code YeastarException} on a refusal. */
    InitialSetup initialSetup(String baseUrl, String tlsSha256, String adminEmail, String adminPassword, String activationCode, String timezone);

    /** The token session shared with the pollers. */
    PseApi api(long pbxId);
}
