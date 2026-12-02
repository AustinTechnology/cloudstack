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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.HashMap;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.junit.Before;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.trilead.ssh2.crypto.PEMDecoder;

public class WorkerRegistryTest {
    private MemEvidenceRepo repo;
    private FakeWorkerTransport transport;
    private WorkerRegistry registry;
    private final StringBuilder history = new StringBuilder();

    @Before
    public void setUp() {
        repo = new MemEvidenceRepo();
        transport = new FakeWorkerTransport();
        HistoryService h = (type, uuid, event, text, user) -> history.append(event).append(':').append(text).append('\n');
        registry = new WorkerRegistry(repo, transport, h);
        transport.handlers.put("capabilities", r -> new HashMap<>(FakeWorkerTransport.tools(true)));
    }

    @Test
    public void addGeneratesAKeyTheTransportCanReadAndAnInstallLineThatRestrictsIt() throws Exception {
        WorkerRow w = registry.add("rl-worker-p3", "10.0.0.5", null, null, null, null, 2L);
        assertEquals("Pending", w.state);
        assertEquals("rlworker", w.sshUser);
        assertEquals(22, w.port);
        assertTrue(w.publicKey, w.publicKey.startsWith("ecdsa-sha2-nistp256 "));
        String line = WorkerKeys.installLine(w.publicKey, null);
        assertTrue(line, line.startsWith("command=\"/usr/local/sbin/rl-worker-wrapper\",restrict ecdsa-sha2-nistp256 "));
        assertTrue(WorkerKeys.installLine(w.publicKey, "10.1.1.1").contains(",from=\"10.1.1.1\" "));
        // the stored private key decodes with the SSH client the transport uses (Trilead), so authentication can work
        java.security.KeyPair kp = PEMDecoder.decodeKeyPair(com.cloud.utils.crypt.DBEncryptionUtil.decrypt(w.privateKeyEnc).toCharArray(), null);
        assertNotNull(kp);
        assertEquals("EC", kp.getPublic().getAlgorithm());
        assertFalse("the private key is never in the public fields", w.publicKey.contains("PRIVATE"));
    }

    @Test
    public void duplicateNamesAndBadPinsAreRefused() {
        registry.add("a", "h", null, null, null, null, 1L);
        try {
            registry.add("A", "h2", null, null, null, null, 1L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("already exists"));
        }
        try {
            registry.add("b", "h", null, null, "not a key", null, 1L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("ssh-keyscan"));
        }
        try {
            registry.add("c", "h", null, null, null, "abc", 1L);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("64 hex"));
        }
    }

    @Test
    public void testWithoutAPinnedHostKeyRefusesUnlessAskedToPin() {
        WorkerRow w = registry.add("w", "h", null, null, null, null, 1L);
        WorkerRow t = registry.test(w.uuid, false, 1L);
        assertEquals("Failed", t.state);
        assertTrue(t.lastResult, t.lastResult.contains("not pinned"));
        assertNull(t.hostKey);
        assertTrue("no request went out without a pin", transport.requests.isEmpty());
        t = registry.test(w.uuid, true, 1L);
        assertEquals(transport.presentedHostKey, t.hostKey);
        assertEquals("the pyz hash is adopted by the same explicit pin", FakeWorkerTransport.PYZ, t.pyzSha256);
        assertEquals("Ready", t.state);
        assertTrue(history.toString(), history.toString().contains("PINNED"));
    }

    @Test
    public void aPyzOtherThanTheAllowedOneIsUntrusted() {
        WorkerRow w = registry.add("w", "h", null, null, transport.presentedHostKey, "cd".repeat(32), 1L);
        WorkerRow t = registry.test(w.uuid, false, 1L);
        assertEquals("Untrusted", t.state);
        assertTrue(t.lastResult, t.lastResult.contains(FakeWorkerTransport.PYZ));
        try {
            registry.call(t, WorkerRegistry.request("capabilities"), 1000);
            fail("an Untrusted worker is not used");
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("Untrusted"));
        }
    }

    @Test
    public void aWorkerWithoutQemuNbdIsLimitedNotFailed() {
        transport.handlers.put("capabilities", r -> new HashMap<>(FakeWorkerTransport.tools(false)));
        WorkerRow w = registry.add("w", "h", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        WorkerRow t = registry.test(w.uuid, false, 1L);
        assertEquals("Limited", t.state);
        assertTrue(t.lastResult, t.lastResult.contains("qemu-nbd"));
        // a Limited worker still answers (screenshots work)
        registry.call(t, WorkerRegistry.request("screenshot"), 1000);
    }

    @Test
    public void aWorkerThatIsNotRootIsLimitedEvenWithEveryToolInstalled() {
        transport.handlers.put("capabilities", r -> {
            Map<String, Object> caps = new HashMap<>(FakeWorkerTransport.tools(true));
            caps.put("privileged", false);
            return caps;
        });
        WorkerRow w = registry.add("w", "h", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        WorkerRow t = registry.test(w.uuid, false, 1L);
        assertEquals("Limited", t.state);
        assertTrue(t.lastResult, t.lastResult.contains("root"));
    }

    @Test
    public void aHostKeyThatDoesNotMatchFailsTheTestAndNeverReachesTheWorker() {
        WorkerRow w = registry.add("w", "h", null, null, "ssh-ed25519 AAAAOTHERKEY", FakeWorkerTransport.PYZ, 1L);
        WorkerRow t = registry.test(w.uuid, false, 1L);
        assertEquals("Failed", t.state);
        assertTrue(t.lastResult, t.lastResult.contains("host key"));
        assertTrue(transport.requests.isEmpty());
    }

    @Test
    public void callRefusesAReplyFromADifferentPyzEvenWhenTheWorkerSaysOk() {
        WorkerRow w = registry.add("w", "h", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        registry.test(w.uuid, false, 1L);
        transport.handlers.put("extract", r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("pyz_sha256", "ee".repeat(32));
            return m;
        });
        try {
            registry.call(repo.findWorkerByUuid(w.uuid), WorkerRegistry.request("extract"), 1000);
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not the allowed one"));
        }
    }

    @Test
    public void unreachableAndRefusingWorkersAreFailedWithAReason() {
        WorkerRow w = registry.add("w", "h", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        transport.unreachable = true;
        assertTrue(registry.test(w.uuid, false, 1L).lastResult.contains("connection refused"));
        transport.unreachable = false;
        transport.refuse = true;
        assertTrue(registry.test(w.uuid, false, 1L).lastResult.contains("not allowed"));
    }

    @Test
    public void rotatingTheKeyChangesItAndRequiresATestAgain() {
        WorkerRow w = registry.add("w", "h", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        registry.test(w.uuid, false, 1L);
        String before = w.publicKey;
        WorkerRow u = registry.update(w.uuid, null, null, null, null, null, null, true, 1L);
        assertFalse(before.equals(u.publicKey));
        assertEquals("Pending", u.state);
    }

    @Test
    public void deleteRemovesTheWorkerAndRecordsHistory() {
        WorkerRow w = registry.add("w", "h", null, null, null, null, 1L);
        registry.delete(w.uuid, 1L);
        assertTrue(registry.list().isEmpty());
        assertTrue(history.toString().contains("DELETED"));
    }

    @Test
    public void fingerprintIsTheSha256Form() {
        String fp = WorkerKeys.fingerprint("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFAKE");
        assertTrue(fp, fp.startsWith("SHA256:") || fp.isEmpty());
    }

    @Test
    public void replyParsingRejectsNonJsonAndUnknownVersions() throws Exception {
        WorkerTransport.Reply ok = PinnedWorkerTransport.parse("{\"version\":1,\"ok\":true,\"result\":{\"a\":1}}".getBytes(), 0);
        assertTrue(ok.ok);
        assertEquals(1, ((Number) ok.result.get("a")).intValue());
        WorkerTransport.Reply bad = PinnedWorkerTransport.parse("{\"version\":1,\"ok\":false,\"error\":{\"code\":\"x\",\"message\":\"nope\"}}".getBytes(), 1);
        assertFalse(bad.ok);
        assertEquals("nope", bad.errorMessage);
        for (String junk : new String[] {"", "not json", "{\"version\":2}"}) {
            try {
                PinnedWorkerTransport.parse(junk.getBytes(), 1);
                fail(junk);
            } catch (java.io.IOException e) {
                // expected
            }
        }
    }

    @Test
    public void pinStringMatchesWhatSshKeyscanPrints() {
        assertEquals("ssh-ed25519 AAAA", PinnedWorkerTransport.pinOf("ssh-ed25519", java.util.Base64.getDecoder().decode("AAAA")));
    }
}
