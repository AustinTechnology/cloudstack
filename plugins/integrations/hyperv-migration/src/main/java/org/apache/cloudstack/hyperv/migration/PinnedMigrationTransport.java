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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.cloudstack.framework.extensions.credentials.ResolvedCredential;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.auth.pubkey.UserAuthPublicKeyFactory;
import org.apache.sshd.client.channel.ClientChannel;
import org.apache.sshd.client.channel.ClientChannelEvent;
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.NamedFactory;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.config.keys.FilePasswordProvider;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.keyprovider.KeyIdentityProvider;
import org.apache.sshd.common.signature.BuiltinSignatures;
import org.apache.sshd.common.signature.Signature;
import org.apache.sshd.common.util.security.SecurityUtils;

/** Internal transport only. Never pass API argument maps directly to the engine. */
final class PinnedMigrationTransport implements MigrationNodeTransport {
    static final String COMMAND = "/usr/local/sbin/hvmigrate-api";
    private static final int REQUEST_LIMIT = 65536;
    private static final int RESPONSE_LIMIT = 4 * 1024 * 1024; // Batched inventory carries per-disk and NIC detail.
    private static final ObjectMapper JSON = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Override
    public Map<String, Object> request(NodeTarget target, Map<String, Object> request, MigrationCredentialVault vault) throws IOException {
        return exchange(target, request, vault::ssh);
    }

    /** The engine exits 1 after a well-formed {@code ok:false}; only its fixed error code is read, never its message. */
    static IOException refusal(byte[] body) {
        try {
            Map<String, Object> parsed = JSON.readValue(body, new TypeReference<Map<String, Object>>() { });
            Object error = parsed.get("error");
            if (Integer.valueOf(1).equals(parsed.get("version")) && Boolean.FALSE.equals(parsed.get("ok")) && error instanceof Map
                    && ((Map<?, ?>) error).get("code") instanceof String && EngineRefusal.NOTHING_CHANGED.contains(((Map<?, ?>) error).get("code"))) {
                return new EngineRefusal((String) ((Map<?, ?>) error).get("code"));
            }
        } catch (Exception e) { /* not a recognisable refusal: an unknown outcome */ }
        return new IOException();
    }

    /**
     * The server chooses its host key type from the client's signature list. The pin holds one type, so offer that type
     * first (a server with several host keys then presents the pinned one) and keep the types the migration key itself
     * can sign with. Without this the client may be offered an ECDSA or RSA host key and the pin never matches.
     */
    static List<NamedFactory<Signature>> signatureFactories(String pinnedHostKey) {
        String algorithm = pinnedHostKey.split(" ", 2)[0];
        List<BuiltinSignatures> order = new ArrayList<>();
        switch (algorithm) {
            case "ssh-ed25519": order.add(BuiltinSignatures.ed25519); break;
            case "ecdsa-sha2-nistp256": order.add(BuiltinSignatures.nistp256); break;
            case "ssh-rsa": order.add(BuiltinSignatures.rsaSHA512); order.add(BuiltinSignatures.rsaSHA256); break;
            default: throw new IllegalArgumentException("Unsupported pinned host key type");
        }
        for (BuiltinSignatures other : List.of(BuiltinSignatures.ed25519, BuiltinSignatures.rsaSHA512, BuiltinSignatures.rsaSHA256)) {
            if (!order.contains(other)) { order.add(other); }
        }
        List<NamedFactory<Signature>> result = new ArrayList<>();
        for (BuiltinSignatures signature : order) { if (signature.isSupported()) { result.add(signature); } }
        return result;
    }

    @FunctionalInterface
    interface IdentitySource { ResolvedCredential open(UUID cluster) throws Exception; }

    /** Inventory and plan probe the Hyper-V host; a job readback of a completed job runs the engine's cleanup preview (25 s in the lab). */
    static long timeoutMillis(Object op) {
        if ("inventory".equals(op) || "plan".equals(op)) { return 150000L; }
        return "job".equals(op) ? 60000L : 20000L;
    }

    Map<String, Object> exchange(NodeTarget target, Map<String, Object> request, IdentitySource identitySource) throws IOException {
        if (!COMMAND.equals(target.fixedCommand()) || !Integer.valueOf(1).equals(request.get("version"))
                || !Set.of("capabilities", "inventory", "targets", "plan", "jobs", "job", "decide", "archive", "restore").contains(request.get("op"))) {
            throw new IOException("Unsupported migration operation");
        }
        byte[] wire = null;
        try (SshClient client = SshClient.setUpDefaultClient()) {
            client.setHostConfigEntryResolver(HostConfigEntryResolver.EMPTY);
            client.setKeyIdentityProvider(KeyIdentityProvider.EMPTY_KEYS_PROVIDER);
            client.setAgentFactory(null);
            client.setUserAuthFactories(List.of(UserAuthPublicKeyFactory.INSTANCE));
            client.setServerKeyVerifier((session, address, key) -> target.pinnedHostKey().equals(PublicKeyEntry.toString(key)));
            client.setSignatureFactories(signatureFactories(target.pinnedHostKey()));
            client.start();
            try (ClientSession session = client.connect(target.sshUser(), target.hostname(), target.port()).verify(5000).getSession()) {
                try (ResolvedCredential identity = identitySource.open(UUID.fromString(target.credentialReference()))) {
                    identity.useSecret(chars -> {
                        ByteBuffer bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
                        try {
                            ByteArrayInputStream input = new ByteArrayInputStream(bytes.array(), bytes.arrayOffset(), bytes.remaining());
                            for (KeyPair key : SecurityUtils.loadKeyPairIdentities(session, NamedResource.ofName("migration-key"), input, FilePasswordProvider.EMPTY)) {
                                session.addPublicKeyIdentity(key);
                            }
                        } finally { Arrays.fill(bytes.array(), (byte) 0); }
                    });
                }
                session.auth().verify(5000);
                wire = JSON.writeValueAsBytes(request);
                if (wire.length > REQUEST_LIMIT) { throw new IOException(); }
                try (ClientChannel channel = session.createExecChannel(COMMAND)) {
                    ByteArrayOutputStream response = new ByteArrayOutputStream();
                    channel.setOut(new OutputStream() {
                        @Override public void write(int b) throws IOException {
                            if (response.size() >= RESPONSE_LIMIT) { throw new IOException(); }
                            response.write(b);
                        }
                        @Override public void write(byte[] b, int off, int len) throws IOException {
                            if (len > RESPONSE_LIMIT - response.size()) { throw new IOException(); }
                            response.write(b, off, len);
                        }
                    });
                    channel.setErr(OutputStream.nullOutputStream());
                    channel.setIn(new ByteArrayInputStream(wire));
                    channel.open().verify(5000);
                    if (!channel.waitFor(Set.of(ClientChannelEvent.CLOSED), timeoutMillis(request.get("op"))).contains(ClientChannelEvent.CLOSED)) { throw new IOException(); }
                    if (!Integer.valueOf(0).equals(channel.getExitStatus())) { throw refusal(response.toByteArray()); }
                    Map<String, Object> result = JSON.readValue(response.toByteArray(), new TypeReference<Map<String, Object>>() { });
                    if (!Integer.valueOf(1).equals(result.get("version")) || !Boolean.TRUE.equals(result.get("ok"))
                            || !(result.get("result") instanceof Map)) { throw new IOException(); }
                    return result;
                }
            }
        } catch (EngineRefusal e) {
            throw e;
        } catch (Exception e) {
            // Operator diagnostics: exception types and throw site only; never the message (it may carry provider text).
            StackTraceElement[] frames = e.getStackTrace(); Throwable root = e; while (root.getCause() != null && root.getCause() != root) { root = root.getCause(); }
            org.apache.logging.log4j.LogManager.getLogger(PinnedMigrationTransport.class).warn("Hyper-V migration node request failed: op={} {} root={} at {}", request.get("op"), e.getClass().getSimpleName(), root.getClass().getSimpleName(), frames.length == 0 ? "" : frames[0].toString());
            // Never include JSON, parser diagnostics, SSH output, vault material, or provider messages.
            throw new IOException("Node request failed. Check the saved pin, credentials and engine status before retrying.");
        } finally {
            if (wire != null) { Arrays.fill(wire, (byte) 0); }
        }
    }
}
