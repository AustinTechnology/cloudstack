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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.cloudstack.framework.extensions.credentials.TestIdentity;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.command.AbstractCommandSupport;
import org.junit.Test;
import com.fasterxml.jackson.databind.ObjectMapper;

public class PinnedMigrationTransportTest {
    @Test public void requiresThePinnedHostAndRunsOnlyTheFixedCommand() throws Exception {
        var gen = KeyPairGenerator.getInstance("RSA"); gen.initialize(2048);
        var host = gen.generateKeyPair(); var client = gen.generateKeyPair();
        ByteArrayOutputStream pem = new ByteArrayOutputStream();
        OpenSSHKeyPairResourceWriter.INSTANCE.writePrivateKey(client, "synthetic", null, pem);
        String cluster = UUID.randomUUID().toString();
        AtomicInteger executions = new AtomicInteger();
        AtomicInteger authentications = new AtomicInteger();
        try (SshServer server = SshServer.setUpDefaultServer()) {
            server.setHost("127.0.0.1"); server.setPort(0); server.setKeyPairProvider(KeyPairProvider.wrap(host));
            server.setPublickeyAuthenticator((user, key, session) -> { authentications.incrementAndGet(); return user.equals("lab") && key.equals(client.getPublic()); });
            server.setCommandFactory((channel, command) -> new AbstractCommandSupport(command, null) {
                @Override public void run() {
                    try {
                        if (!PinnedMigrationTransport.COMMAND.equals(command)) { onExit(1); return; }
                        Map<?, ?> request = new ObjectMapper().readValue(getInputStream().readAllBytes(), Map.class);
                        if (!Map.of("version", 1, "op", "capabilities").equals(request)) { onExit(1); return; }
                        executions.incrementAndGet();
                        getOutputStream().write("{\"version\":1,\"ok\":true,\"result\":{}}".getBytes(StandardCharsets.UTF_8));
                        getOutputStream().flush(); onExit(0);
                    } catch (Exception e) { onExit(1); }
                }
            });
            server.start();
            var transport = new PinnedMigrationTransport();
            PinnedMigrationTransport.IdentitySource identity = id -> TestIdentity.of(pem.toString(StandardCharsets.US_ASCII).toCharArray());
            var wrong = new MigrationNodeTransport.NodeTarget("127.0.0.1", server.getPort(), "lab", cluster, PublicKeyEntry.toString(client.getPublic()), "", PinnedMigrationTransport.COMMAND);
            Map<String, Object> request = Map.of("version", 1, "op", "capabilities");
            assertThrows(IOException.class, () -> transport.exchange(wrong, request, identity));
            assertEquals(0, authentications.get());
            var target = new MigrationNodeTransport.NodeTarget("127.0.0.1", server.getPort(), "lab", cluster, PublicKeyEntry.toString(host.getPublic()), "", PinnedMigrationTransport.COMMAND);
            assertEquals(Map.of(), transport.exchange(target, request, identity).get("result"));
            assertEquals(1, executions.get());
        }
    }
}
