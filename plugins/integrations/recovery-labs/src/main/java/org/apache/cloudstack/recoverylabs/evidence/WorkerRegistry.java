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

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.evidence.WorkerTransport.Reply;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Worker lifecycle and the one place that talks to a worker: key generation, host-key and pyz pinning, test, and {@link #call} which refuses a reply
 * from a pyz other than the allowed one. The private key is decrypted only for the length of a call.
 */
public class WorkerRegistry {
    public static final int PROTOCOL = 1;
    private static final ObjectMapper JSON = new ObjectMapper();
    /** Tools offline extraction needs; a worker without them still screenshots and falls back to QGA. */
    static final String[] OFFLINE_TOOLS = {"qemu-nbd", "rbd", "mount", "blkid"};

    @Inject
    private EvidenceRepo repo;
    @Inject
    private WorkerTransport transport;
    @Inject
    private HistoryService history;

    public WorkerRegistry() {
    }

    public WorkerRegistry(EvidenceRepo repo, WorkerTransport transport, HistoryService history) {
        this.repo = repo;
        this.transport = transport;
        this.history = history;
    }

    public List<WorkerRow> list() {
        return repo.listWorkers();
    }

    /** A worker by numeric id or by uuid, or null. */
    public WorkerRow find(String idOrUuid) {
        if (StringUtils.isBlank(idOrUuid)) {
            return null;
        }
        WorkerRow w = repo.findWorkerByUuid(idOrUuid.trim());
        if (w == null && StringUtils.isNumeric(idOrUuid.trim())) {
            w = repo.findWorker(Long.parseLong(idOrUuid.trim()));
        }
        return w;
    }

    public WorkerRow add(String name, String host, Integer port, String sshUser, String hostKey, String pyzSha256, Long userId) {
        if (StringUtils.isAnyBlank(name, host)) {
            throw new IllegalArgumentException("A worker needs a name and a host");
        }
        for (WorkerRow o : repo.listWorkers()) {
            if (o.name.equalsIgnoreCase(name.trim())) {
                throw new IllegalArgumentException("A worker named " + name.trim() + " already exists");
            }
        }
        WorkerRow w = new WorkerRow();
        w.name = name.trim();
        w.host = host.trim();
        w.port = port == null ? 22 : port;
        w.sshUser = StringUtils.defaultIfBlank(sshUser, "rlworker");
        WorkerKeys.Pair k = WorkerKeys.generate("rl-worker-" + w.name);
        w.privateKeyEnc = DBEncryptionUtil.encrypt(k.privatePem);
        w.publicKey = k.publicLine;
        w.hostKey = checkHostKey(hostKey);
        w.pyzSha256 = checkHash(pyzSha256);
        w.state = "Pending";
        w.lastResult = w.hostKey == null ? "Pin the host key (run Test with pin)" : "Not tested yet";
        repo.insertWorker(w);
        history.record("worker", w.uuid, "CREATED", "Worker " + w.name + " added at " + w.host, userId);
        return w;
    }

    public WorkerRow update(String id, String name, String host, Integer port, String sshUser, String hostKey, String pyzSha256, boolean rotateKey, Long userId) {
        WorkerRow w = require(id);
        boolean reset = false;
        if (StringUtils.isNotBlank(name)) {
            w.name = name.trim();
        }
        if (StringUtils.isNotBlank(host) && !host.trim().equals(w.host)) {
            w.host = host.trim();
            reset = true;
        }
        if (port != null && port != w.port) {
            w.port = port;
            reset = true;
        }
        if (StringUtils.isNotBlank(sshUser) && !sshUser.trim().equals(w.sshUser)) {
            w.sshUser = sshUser.trim();
            reset = true;
        }
        if (StringUtils.isNotBlank(hostKey)) {
            w.hostKey = checkHostKey(hostKey);
            reset = true;
        }
        if (StringUtils.isNotBlank(pyzSha256)) {
            w.pyzSha256 = checkHash(pyzSha256);
            reset = true;
        }
        if (rotateKey) {
            // The new key only works once the admin puts the new install line on the worker, so the worker is not Ready until it is tested again.
            WorkerKeys.Pair k = WorkerKeys.generate("rl-worker-" + w.name);
            w.privateKeyEnc = DBEncryptionUtil.encrypt(k.privatePem);
            w.publicKey = k.publicLine;
            reset = true;
        }
        if (reset) {
            w.state = "Pending";
            w.lastResult = "Changed: test the worker again";
        }
        repo.saveWorker(w);
        history.record("worker", w.uuid, "UPDATED", "Worker " + w.name + " updated" + (rotateKey ? " (key rotated)" : ""), userId);
        return w;
    }

    public void delete(String id, Long userId) {
        WorkerRow w = require(id);
        repo.deleteWorker(w.id);
        history.record("worker", w.uuid, "DELETED", "Worker " + w.name + " deleted", userId);
    }

    /**
     * Tests the worker: connect with the pinned host key, authenticate, ask for {@code capabilities} and compare the pyz hash.
     *
     * @param pin when true, a worker with no pinned host key (or no allowed pyz hash) is given the one it presents, which is an explicit admin
     * action: the caller shows the fingerprints so the admin can compare them with the worker's console
     */
    public WorkerRow test(String id, boolean pin, Long userId) {
        WorkerRow w = require(id);
        String result;
        String state;
        try {
            if (w.hostKey == null) {
                if (!pin) {
                    throw new IllegalStateException("The host key is not pinned yet: test with pin to pin the one the worker presents");
                }
                w.hostKey = transport.fetchHostKey(w.host, w.port);
                history.record("worker", w.uuid, "PINNED", "Pinned host key " + WorkerKeys.fingerprint(w.hostKey), userId);
            }
            Map<String, Object> req = request("capabilities");
            Reply r = transport.call(w.host, w.port, w.sshUser, DBEncryptionUtil.decrypt(w.privateKeyEnc), w.hostKey, req, 30000);
            if (!r.ok) {
                throw new IllegalStateException("The worker refused: " + StringUtils.defaultIfBlank(r.errorMessage, r.errorCode));
            }
            String running = String.valueOf(r.result.get("pyz_sha256"));
            w.runningPyzSha256 = running;
            w.capabilities = JSON.writeValueAsString(r.result);
            if (w.pyzSha256 == null && pin) {
                w.pyzSha256 = checkHash(running);
                history.record("worker", w.uuid, "PINNED", "Allowed pyz hash " + running, userId);
            }
            if (w.pyzSha256 == null) {
                state = "Untrusted";
                result = "The worker runs rl-worker.pyz " + running + ", which is not allowed yet: compare it with your build and test with pin";
            } else if (!w.pyzSha256.equalsIgnoreCase(running)) {
                state = "Untrusted";
                result = "The worker runs rl-worker.pyz " + running + " but " + w.pyzSha256 + " is allowed";
            } else {
                List<String> missing = missingTools(r.result);
                if (missing.isEmpty()) {
                    state = "Ready";
                    result = "Ready: screenshot and offline extraction available";
                } else {
                    state = "Limited";
                    result = "Reachable; offline extraction unavailable, missing " + String.join(", ", missing) + " (screenshots and QGA still work)";
                }
            }
        } catch (IOException | RuntimeException e) {
            state = "Failed";
            result = StringUtils.abbreviate(e.getMessage(), 900);
        }
        w.state = state;
        w.lastResult = result;
        w.lastTested = Instant.now();
        repo.saveWorker(w);
        history.record("worker", w.uuid, "TESTED", "Worker " + w.name + ": " + state + " - " + result, userId);
        return w;
    }

    @SuppressWarnings("unchecked")
    static List<String> missingTools(Map<String, Object> caps) {
        List<String> missing = new java.util.ArrayList<>();
        Object t = caps.get("tools");
        Map<String, Object> tools = t instanceof Map ? (Map<String, Object>) t : new HashMap<>();
        for (String need : OFFLINE_TOOLS) {
            if (!Boolean.TRUE.equals(tools.get(need))) {
                missing.add(need);
            }
        }
        // a worker that reports it is not root (and has no sudo line) cannot qemu-nbd or mount, whatever is installed
        if (Boolean.FALSE.equals(caps.get("privileged"))) {
            missing.add("root");
        }
        return missing;
    }

    public static Map<String, Object> request(String op) {
        Map<String, Object> req = new HashMap<>();
        req.put("version", PROTOCOL);
        req.put("op", op);
        return req;
    }

    /**
     * One request to a worker that is Ready or Limited. A reply that names a different pyz than the one allowed is refused: the worker's wrapper
     * already enforces its allowlist, this is the plugin's own check on the same fact.
     */
    public Map<String, Object> call(WorkerRow w, Map<String, Object> request, long timeoutMillis) {
        if (!"Ready".equals(w.state) && !"Limited".equals(w.state)) {
            throw new CloudRuntimeException("Worker " + w.name + " is " + w.state + ": " + StringUtils.defaultString(w.lastResult));
        }
        try {
            Reply r = transport.call(w.host, w.port, w.sshUser, DBEncryptionUtil.decrypt(w.privateKeyEnc), w.hostKey, request, timeoutMillis);
            Object pyz = r.result.get("pyz_sha256");
            if (r.ok && w.pyzSha256 != null && (pyz == null || !w.pyzSha256.equalsIgnoreCase(String.valueOf(pyz)))) {
                throw new CloudRuntimeException("Worker " + w.name + " answered from a pyz that is not the allowed one");
            }
            if (!r.ok) {
                throw new CloudRuntimeException("Worker " + w.name + ": " + StringUtils.defaultIfBlank(r.errorMessage, r.errorCode));
            }
            return r.result;
        } catch (IOException e) {
            throw new CloudRuntimeException("Worker " + w.name + " is unreachable: " + e.getMessage(), e);
        }
    }

    private WorkerRow require(String id) {
        WorkerRow w = find(id);
        if (w == null) {
            throw new IllegalArgumentException("Unknown worker " + id);
        }
        return w;
    }

    static String checkHostKey(String hostKey) {
        if (StringUtils.isBlank(hostKey)) {
            return null;
        }
        String[] p = hostKey.trim().split("\\s+");
        if (p.length < 2 || !p[0].matches("(ssh|ecdsa)-[a-z0-9-]+")) {
            throw new IllegalArgumentException("The host key must be '<algorithm> <base64>', as printed by ssh-keyscan");
        }
        return p[0] + " " + p[1];
    }

    static String checkHash(String h) {
        if (StringUtils.isBlank(h)) {
            return null;
        }
        String x = h.trim().toLowerCase();
        if (!x.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A pyz hash is 64 hex characters (sha256sum rl-worker.pyz)");
        }
        return x;
    }

    /** Request JSON as a string, for tests that assert what went to the worker. */
    static String json(Object o) throws JsonProcessingException {
        return JSON.writeValueAsString(o);
    }
}
