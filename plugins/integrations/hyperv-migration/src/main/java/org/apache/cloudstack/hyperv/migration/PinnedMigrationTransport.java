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

import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.cloudstack.framework.extensions.credentials.ResolvedCredential;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trilead.ssh2.ChannelCondition;
import com.trilead.ssh2.Connection;
import com.trilead.ssh2.Session;

/** Internal transport only. Never pass API argument maps directly to the engine. */
final class PinnedMigrationTransport implements MigrationNodeTransport {
    static final String COMMAND = "/usr/local/sbin/hvmigrate-api";
    private static final int LIMIT = 65536;
    private static final ObjectMapper JSON = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Override
    public Map<String, Object> request(NodeTarget target, Map<String, Object> request, MigrationCredentialVault vault) throws IOException {
        if (!COMMAND.equals(target.fixedCommand()) || !Integer.valueOf(1).equals(request.get("version"))
                || !Set.of("capabilities", "inventory", "targets", "jobs", "job", "archive", "restore").contains(request.get("op"))) {
            throw new IOException("Unsupported migration operation");
        }
        byte[] wire = null;
        Connection connection = new Connection(target.hostname(), target.port());
        try {
            String[] pin = target.pinnedHostKey().split(" ", -1);
            if (pin.length != 2) { throw new IOException(); }
            byte[] expected = Base64.getDecoder().decode(pin[1]);
            connection.connect((host, port, algorithm, key) -> algorithm.equals(pin[0]) && MessageDigest.isEqual(expected, key), 5000, 5000, 15000);
            try (ResolvedCredential identity = vault.ssh(UUID.fromString(target.credentialReference()))) {
                identity.useSecret(key -> {
                    if (!connection.authenticateWithPublicKey(target.sshUser(), key, null)) { throw new IOException(); }
                });
            }
            wire = JSON.writeValueAsBytes(request);
            if (wire.length > LIMIT) { throw new IOException(); }
            Session session = connection.openSession();
            try {
                session.execCommand(COMMAND);
                try (OutputStream stdin = session.getStdin()) { stdin.write(wire); }
                // Drain only after EOF; response limit fits within the SSH receive window.
                // A chatty peer fills the window and times out instead of allocating unbounded memory.
                int condition = session.waitForCondition(ChannelCondition.EOF | ChannelCondition.CLOSED, 20000);
                if ((condition & ChannelCondition.TIMEOUT) != 0) { throw new IOException(); }
                byte[] reply = session.getStdout().readNBytes(LIMIT + 1);
                if (reply.length > LIMIT) { throw new IOException(); }
                Map<String, Object> result = JSON.readValue(reply, new TypeReference<Map<String, Object>>() { });
                if (!Integer.valueOf(1).equals(result.get("version")) || !Boolean.TRUE.equals(result.get("ok"))
                        || !(result.get("result") instanceof Map)) { throw new IOException(); }
                return result;
            } finally { session.close(); }
        } catch (Exception e) {
            // Never include JSON, parser diagnostics, SSH output, vault material, or provider messages.
            throw new IOException("Node request failed. Check the saved pin, credentials and engine status before retrying.");
        } finally {
            if (wire != null) { Arrays.fill(wire, (byte) 0); }
            connection.close();
        }
    }
}
