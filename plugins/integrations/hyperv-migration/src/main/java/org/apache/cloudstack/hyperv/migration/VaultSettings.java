// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import org.apache.cloudstack.framework.extensions.credentials.CredentialRef;
import org.apache.cloudstack.framework.extensions.credentials.OpenBaoCredentialResolver;

/** Only the server operator controls this directory and the exact UUID/kind grants. */
final class VaultSettings {
    static OpenBaoCredentialResolver open() throws Exception {
        Path dir = Path.of("/etc/cloudstack/management/hvmigrate");
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(dir.resolve("vault.properties"))) { p.load(in); }
        Set<CredentialRef> grants = new HashSet<>();
        for (String entry : p.getProperty("allowed", "").split(",")) {
            String[] pair = entry.trim().split(":", -1);
            if (pair.length != 2) { throw new IllegalStateException("Invalid vault grant"); }
            grants.add(new CredentialRef(UUID.fromString(pair[0]), CredentialRef.Kind.valueOf(pair[1])));
        }
        char[] role = Files.readString(dir.resolve("role-id")).strip().toCharArray();
        char[] secret = Files.readString(dir.resolve("secret-id")).strip().toCharArray();
        try { return new OpenBaoCredentialResolver(URI.create(p.getProperty("endpoint")), dir.resolve("ca.pem"), role, secret, grants); }
        finally { Arrays.fill(role, (char) 0); Arrays.fill(secret, (char) 0); }
    }
}
