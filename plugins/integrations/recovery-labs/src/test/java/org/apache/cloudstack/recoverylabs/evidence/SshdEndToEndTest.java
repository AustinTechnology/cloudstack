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
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/**
 * The real transport against a real unprivileged sshd: plugin-generated ECDSA key, pinned host key, forced command, the shell wrapper's hash
 * allowlist and the built rl-worker.pyz answering {@code capabilities}. Skipped unless {@code -Drl.e2e=true} and {@code -Drl.worker.src=<dir of
 * tools/recovery-labs-worker>} are given (the runner has sshd, ssh-keygen and python3; a laptop may not).
 */
public class SshdEndToEndTest {
    private Path dir;
    private Process sshd;
    private int port;
    private String hostKey;
    private WorkerKeys.Pair key;
    private String pyzHash;
    private Path allowed;

    @Before
    public void setUp() throws Exception {
        Assume.assumeTrue("set -Drl.e2e=true to run", "true".equals(System.getProperty("rl.e2e")));
        Path src = new File(System.getProperty("rl.worker.src", "../../../tools/recovery-labs-worker")).toPath().toAbsolutePath();
        dir = Files.createTempDirectory("rl-e2e");
        run(src.toFile(), "python3", src.resolve("build.py").toString(), dir.resolve("dist").toString());
        pyzHash = new String(Files.readAllBytes(dir.resolve("dist/rl-worker.pyz.sha256")), StandardCharsets.UTF_8).split("\\s+")[0];
        allowed = dir.resolve("allowed.sha256");
        Files.write(allowed, (pyzHash + "\n").getBytes(StandardCharsets.UTF_8));
        // the shipped wrapper with its fixed paths pointed at the temp dir and the sudo step dropped (this sshd runs as an ordinary user)
        String wrapper = new String(Files.readAllBytes(src.resolve("rl-worker-wrapper")), StandardCharsets.UTF_8)
                .replace("/opt/rl-worker/rl-worker.pyz", dir.resolve("dist/rl-worker.pyz").toString())
                .replace("/etc/rl-worker/allowed.sha256", allowed.toString())
                .replace("exec sudo -n /usr/bin/python3", "exec python3");
        Path wrapperFile = dir.resolve("wrapper.sh");
        Files.write(wrapperFile, wrapper.getBytes(StandardCharsets.UTF_8));
        wrapperFile.toFile().setExecutable(true);
        run(dir.toFile(), "ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", dir.resolve("hk").toString());
        String[] pub = new String(Files.readAllBytes(dir.resolve("hk.pub")), StandardCharsets.UTF_8).trim().split(" ");
        hostKey = pub[0] + " " + pub[1];
        key = WorkerKeys.generate("rl-e2e");
        String line = WorkerKeys.installLine(key.publicLine, null).replace(WorkerKeys.WRAPPER, wrapperFile.toString());
        Files.write(dir.resolve("ak"), (line + "\n").getBytes(StandardCharsets.UTF_8));
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            port = s.getLocalPort();
        }
        Files.write(dir.resolve("cfg"), ("Port " + port + "\nListenAddress 127.0.0.1\nHostKey " + dir.resolve("hk") + "\nPidFile " + dir.resolve("pid")
                + "\nUsePAM no\nPasswordAuthentication no\nStrictModes no\nAuthorizedKeysFile " + dir.resolve("ak") + "\n").getBytes(StandardCharsets.UTF_8));
        sshd = new ProcessBuilder("/usr/sbin/sshd", "-D", "-e", "-f", dir.resolve("cfg").toString()).redirectErrorStream(true)
                .redirectOutput(dir.resolve("sshd.log").toFile()).start();
        for (int i = 0; i < 50; i++) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 200);
                return;
            } catch (IOException e) {
                Thread.sleep(100);
            }
        }
        fail("sshd did not start: " + new String(Files.readAllBytes(dir.resolve("sshd.log")), StandardCharsets.UTF_8));
    }

    @After
    public void tearDown() {
        if (sshd != null) {
            sshd.destroy();
        }
    }

    private static void run(File cwd, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(cwd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(String.join(" ", cmd) + ": " + out, p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0);
    }

    private WorkerTransport.Reply call(String pin, Map<String, Object> req) throws IOException {
        return new PinnedWorkerTransport().call("127.0.0.1", port, System.getProperty("user.name"), key.privatePem, pin, req, 30000);
    }

    @Test
    public void capabilitiesThroughTheForcedCommandWithThePinnedKey() throws Exception {
        assertEquals(hostKey, new PinnedWorkerTransport().fetchHostKey("127.0.0.1", port));
        WorkerTransport.Reply r = call(hostKey, WorkerRegistry.request("capabilities"));
        assertTrue(r.errorCode + " " + r.errorMessage, r.ok);
        assertNotNull(r.result.get("tools"));
        assertEquals("the worker reports the hash of the pyz it runs from", pyzHash, r.result.get("pyz_sha256"));
    }

    @Test
    public void aWorkerErrorComesBackAsAnErrorReply() throws Exception {
        Map<String, Object> bad = WorkerRegistry.request("extract");
        bad.put("id", "not-rl");
        WorkerTransport.Reply r = call(hostKey, bad);
        assertFalse(r.ok);
        assertEquals("refused", r.errorCode);
    }

    @Test
    public void aDifferentHostKeyIsRefusedBeforeAnythingIsSent() throws Exception {
        try {
            call("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOTHEROTHEROTHEROTHEROTHEROTHEROTHEROTHEROTHER", WorkerRegistry.request("capabilities"));
            fail();
        } catch (IOException e) {
            // expected: the pin did not match
        }
    }

    @Test
    public void aPyzOutsideTheAllowlistIsNotStartedByTheWrapper() throws Exception {
        Files.write(allowed, ("0000000000000000000000000000000000000000000000000000000000000000\n").getBytes(StandardCharsets.UTF_8));
        WorkerTransport.Reply r = call(hostKey, WorkerRegistry.request("capabilities"));
        assertFalse(r.ok);
        assertEquals("pyz_not_allowed", r.errorCode);
    }

    @Test
    public void theClientCannotChooseWhatRuns() throws Exception {
        // a request that is not the protocol's is answered by the worker's own parser, whatever the client puts on stdin
        WorkerTransport.Reply r = call(hostKey, Collections.singletonMap("op", "rm -rf /"));
        assertFalse(r.ok);
    }
}
