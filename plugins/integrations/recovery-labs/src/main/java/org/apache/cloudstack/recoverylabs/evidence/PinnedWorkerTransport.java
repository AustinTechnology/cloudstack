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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trilead.ssh2.ChannelCondition;
import com.trilead.ssh2.Connection;
import com.trilead.ssh2.ServerHostKeyVerifier;
import com.trilead.ssh2.Session;

/** {@link WorkerTransport} over the Trilead SSH client that cloud-utils already ships, with the host key pinned. */
public class PinnedWorkerTransport implements WorkerTransport {
    /** The command string is fixed and meaningless: the key is restricted to the forced command on the worker. */
    static final String COMMAND = "rl-worker";
    static final int MAX_REQUEST = 4 * 1024 * 1024;
    static final int MAX_REPLY = 64 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    static String pinOf(String algorithm, byte[] key) {
        return algorithm + " " + Base64.getEncoder().encodeToString(key);
    }

    @Override
    public String fetchHostKey(String host, int port) throws IOException {
        AtomicReference<String> seen = new AtomicReference<>();
        Connection c = new Connection(host, port);
        try {
            c.connect((ServerHostKeyVerifier) (h, p, algorithm, key) -> {
                seen.set(pinOf(algorithm, key));
                return true;
            }, 8000, 8000);
        } finally {
            c.close();
        }
        if (seen.get() == null) {
            throw new IOException("The worker presented no host key");
        }
        return seen.get();
    }

    @Override
    public Reply call(String host, int port, String user, String privateKeyPem, String hostKey, Map<String, Object> request, long timeoutMillis)
            throws IOException {
        if (StringUtils.isBlank(hostKey)) {
            throw new IOException("The worker has no pinned host key");
        }
        byte[] wire = JSON.writeValueAsBytes(request);
        if (wire.length > MAX_REQUEST) {
            throw new IOException("Worker request is too large");
        }
        Connection c = new Connection(host, port);
        try {
            c.connect((h, p, algorithm, key) -> hostKey.trim().equals(pinOf(algorithm, key)), 8000, 8000);
            if (!c.authenticateWithPublicKey(user, privateKeyPem.toCharArray(), null)) {
                throw new IOException("The worker refused the plugin's key");
            }
            Session s = c.openSession();
            try {
                s.execCommand(COMMAND);
                s.getStdin().write(wire);
                s.getStdin().close();
                byte[] out = drain(s, timeoutMillis);
                Integer exit = s.getExitStatus();
                return parse(out, exit);
            } finally {
                s.close();
            }
        } finally {
            c.close();
        }
    }

    private static byte[] drain(Session s, long timeoutMillis) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        InputStream stdout = s.getStdout();
        InputStream stderr = s.getStderr();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        while (true) {
            if (stdout.available() == 0 && stderr.available() == 0) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    throw new IOException("The worker did not answer in time");
                }
                int cond = await(s, ChannelCondition.STDOUT_DATA | ChannelCondition.STDERR_DATA | ChannelCondition.EOF | ChannelCondition.CLOSED,
                        left);
                if ((cond & ChannelCondition.TIMEOUT) != 0) {
                    throw new IOException("The worker did not answer in time");
                }
                if ((cond & (ChannelCondition.EOF | ChannelCondition.CLOSED)) != 0 && stdout.available() == 0 && stderr.available() == 0) {
                    break;
                }
            }
            while (stdout.available() > 0) {
                int n = stdout.read(buf);
                if (n < 0) {
                    break;
                }
                if (out.size() + n > MAX_REPLY) {
                    throw new IOException("Worker reply is too large");
                }
                out.write(buf, 0, n);
            }
            while (stderr.available() > 0) {
                int n = stderr.read(buf);
                if (n < 0) {
                    break;
                }
                // the worker's diagnostics are read to keep the channel moving and never surfaced: they may carry paths and guest names
            }
        }
        await(s, ChannelCondition.EXIT_STATUS, 5000);
        return out.toByteArray();
    }

    private static int await(Session s, int conditions, long millis) throws IOException {
        try {
            return s.waitForCondition(conditions, millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for the worker");
        }
    }

    static Reply parse(byte[] body, Integer exit) throws IOException {
        JsonNode root;
        try {
            root = JSON.readTree(new String(body, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IOException("The worker's reply was not JSON (exit " + exit + ")");
        }
        if (root == null || !root.isObject() || root.path("version").asInt() != 1) {
            throw new IOException("The worker's reply has an unknown version");
        }
        Reply r = new Reply();
        r.ok = root.path("ok").asBoolean(false);
        if (r.ok) {
            r.result = JSON.convertValue(root.path("result"), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
        } else {
            r.errorCode = root.path("error").path("code").asText("error");
            r.errorMessage = root.path("error").path("message").asText("");
        }
        return r;
    }
}
