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
package org.apache.cloudstack.storage.sharedfs.smb.channel;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel;
import org.apache.cloudstack.storage.sharedfs.smb.core.Redact;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.agent.api.Answer;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.dao.VMInstanceDao;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The management-side guest agent channel (DESIGN 7.2, P5): every call is one instance action of the VM's External orchestrator extension
 * ({@code guestping}, {@code guestfilewrite}, {@code guestexec}), sent through {@link ExtensionsManager#runInstanceGuestAction} to the host agent that
 * serves the VM's cluster. The extension talks to the QEMU guest agent through the hypervisor's API; there is no IP path to the guest.
 *
 * <p>Secrets: file content and stdin travel only as the base64 parameters of the action ({@code content}, {@code stdin}); they are never put in an
 * argument list, a log line or an exception message here. The framework masks both parameters in its command log. Limits are those of the
 * extension (file 46080 bytes, stdin 46080 bytes, one exec call 1..600 s); a longer timeout is served by resuming the same process by pid.</p>
 */
public class ExtensionGuestAgentChannel implements GuestAgentChannel {
    private static final Logger LOG = LogManager.getLogger(ExtensionGuestAgentChannel.class);

    /** The extension's cap on file content and on stdin, before base64. */
    public static final int MAX_BYTES = 46080;
    /** The extension's cap on the time one exec call watches its process. */
    public static final int MAX_CALL_SECONDS = 600;
    static final int PING_WAIT_SECONDS = 60;
    /** What a call may take beyond the time of its process: the guest agent round trips and the extension script's own start. */
    static final int CALL_MARGIN_SECONDS = 60;
    private static final int MAX_MESSAGE = 300;

    @Inject
    private ExtensionsManager extensions;
    @Inject
    private VMInstanceDao vms;

    public ExtensionGuestAgentChannel() {
    }

    ExtensionGuestAgentChannel(ExtensionsManager extensions, VMInstanceDao vms) {
        this.extensions = extensions;
        this.vms = vms;
    }

    @Override
    public boolean ping(long vmId) {
        try {
            JsonObject r = call(vmId, ExtensionsManager.GUEST_PING_ACTION, new HashMap<>(), PING_WAIT_SECONDS);
            return r.has("reachable") && r.get("reachable").getAsBoolean();
        } catch (GuestAgentException | RuntimeException e) {
            // ping answers "not yet"; the reason is only for the log (it carries no payload)
            LOG.debug("Guest agent ping of VM {} failed: {}", vmId, e.getMessage());
            return false;
        }
    }

    @Override
    public void writeFile(long vmId, String path, byte[] content, String mode) throws GuestAgentException {
        if (content == null) {
            throw new GuestAgentException("No content to write");
        }
        if (content.length > MAX_BYTES) {
            throw new GuestAgentException("The file is " + content.length + " bytes; the guest agent channel writes at most " + MAX_BYTES);
        }
        requirePath(path);
        boolean mode0 = StringUtils.isNotEmpty(mode);
        if (mode0 && !mode.matches("[0-7]{3,4}")) {
            throw new GuestAgentException("The file mode must be octal, such as 0600");
        }
        if (mode0 && (Integer.parseInt(mode, 8) & 077) == 0 && path.startsWith("/")) {
            // Proxmox writes a file with default permissions and the extension narrows it afterwards, so a secret file goes into a directory only
            // root can enter. mkdir -p leaves an existing directory as it is.
            String parent = path.substring(0, Math.max(path.lastIndexOf('/'), 1));
            ExecResult r = exec(vmId, List.of("mkdir", "-p", "-m", "0700", "--", parent), null, 30);
            if (r.exitCode != 0) {
                throw new GuestAgentException("Could not prepare the directory for a secret file (exit " + r.exitCode + ")");
            }
        }
        Map<String, Object> p = new HashMap<>();
        p.put("path", path);
        p.put("content", Base64.getEncoder().encodeToString(content));
        if (mode0) {
            p.put("mode", mode);
        }
        JsonObject r = call(vmId, ExtensionsManager.GUEST_FILE_WRITE_ACTION, p, 120);
        if (r.has("bytes") && r.get("bytes").getAsInt() != content.length) {
            throw new GuestAgentException("The guest agent wrote " + r.get("bytes").getAsInt() + " of " + content.length + " bytes");
        }
    }

    @Override
    public ExecResult exec(long vmId, List<String> argv, String stdin, int timeoutSeconds) throws GuestAgentException {
        if (argv == null || argv.isEmpty()) {
            throw new GuestAgentException("No command to run");
        }
        if (timeoutSeconds < 1) {
            throw new GuestAgentException("The timeout must be at least one second");
        }
        Map<String, Object> first = new HashMap<>();
        first.put("argv", argv);
        if (StringUtils.isNotEmpty(stdin)) {
            byte[] raw = stdin.getBytes(StandardCharsets.UTF_8);
            if (raw.length > MAX_BYTES) {
                throw new GuestAgentException("The standard input is " + raw.length + " bytes; the guest agent channel passes at most " + MAX_BYTES);
            }
            if (stdin.indexOf('\0') >= 0) {
                throw new GuestAgentException("The standard input must not contain NUL");
            }
            first.put("stdin", Base64.getEncoder().encodeToString(raw));
        }
        long deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000L;
        Map<String, Object> params = first;
        long pid = 0;
        while (true) {
            int remaining = (int) Math.max(1, (deadline - System.nanoTime() + 999_999_999L) / 1_000_000_000L);
            int slice = Math.min(remaining, MAX_CALL_SECONDS);
            params.put("timeout", slice);
            JsonObject r = call(vmId, ExtensionsManager.GUEST_EXEC_ACTION, params, slice + CALL_MARGIN_SECONDS, true);
            if (r.has("pid") && r.get("pid").isJsonPrimitive()) {
                pid = r.get("pid").getAsLong();
            }
            if (isTrue(r, "exited")) {
                return result(r);
            }
            if (!isTrue(r, "timed_out") || pid <= 0) {
                throw new GuestAgentException(describe("exec", r));
            }
            if (System.nanoTime() >= deadline) {
                throw new GuestAgentTimeoutException("The command did not finish within " + timeoutSeconds
                        + " seconds; it was left running in the guest (process " + pid + ")");
            }
            // still running and time is left: keep watching the same process, nothing is sent again
            params = new HashMap<>();
            params.put("pid", Long.toString(pid));
        }
    }

    private static ExecResult result(JsonObject r) {
        int exit;
        if (r.has("exitcode") && !r.get("exitcode").isJsonNull()) {
            exit = r.get("exitcode").getAsInt();
        } else if (r.has("signal") && !r.get("signal").isJsonNull()) {
            exit = 128 + r.get("signal").getAsInt();
        } else {
            exit = -1;
        }
        return new ExecResult(exit, text(r, "stdout"), text(r, "stderr"));
    }

    private static String text(JsonObject r, String key) {
        return r.has(key) && !r.get(key).isJsonNull() ? r.get(key).getAsString() : "";
    }

    private static boolean isTrue(JsonObject r, String key) {
        if (!r.has(key) || r.get(key).isJsonNull()) {
            return false;
        }
        JsonElement e = r.get(key);
        return e.isJsonPrimitive() && (e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : "1".equals(e.getAsString()) || "true".equalsIgnoreCase(e.getAsString()));
    }

    private static void requirePath(String path) throws GuestAgentException {
        if (path == null || path.length() > 1024 || path.indexOf('\n') >= 0 || path.indexOf('\0') >= 0 || !(path.startsWith("/") || path.matches("[A-Za-z]:\\\\.*"))
                || ("/" + path.replace('\\', '/') + "/").contains("/../")) {
            throw new GuestAgentException("The path must be absolute, without .. and at most 1024 characters");
        }
    }

    private JsonObject call(long vmId, String action, Map<String, Object> params, int waitSeconds) throws GuestAgentException {
        return call(vmId, action, params, waitSeconds, false);
    }

    /**
     * One extension call. A failure answer is an error unless {@code keepErrorAnswer} and the details are a JSON object (exec reports a process
     * that outlived its timeout as an error answer that still carries the pid).
     */
    private JsonObject call(long vmId, String action, Map<String, Object> params, int waitSeconds, boolean keepErrorAnswer) throws GuestAgentException {
        VirtualMachine vm = vms.findById(vmId);
        if (vm == null) {
            throw new GuestAgentException("The VM " + vmId + " does not exist");
        }
        Answer answer;
        try {
            answer = extensions.runInstanceGuestAction(vm, action, params, waitSeconds);
        } catch (RuntimeException e) {
            // the exception text is the framework's own and carries no parameter; redact anyway
            throw new GuestAgentException("The guest agent action " + action + " could not be sent: " + clip(e.getMessage()), e);
        }
        if (answer == null) {
            throw new GuestAgentException("The guest agent action " + action + " got no answer");
        }
        JsonObject json = parse(answer.getDetails());
        if (json != null && (answer.getResult() ? !"error".equals(string(json, "status")) : keepErrorAnswer)) {
            return json;
        }
        if (json != null) {
            throw new GuestAgentException(describe(action, json));
        }
        throw new GuestAgentException("The guest agent action " + action + " failed: " + clip(answer.getDetails()));
    }

    private static String describe(String action, JsonObject json) {
        String err = string(json, "error");
        if (err == null) {
            err = string(json, "message");
        }
        return "The guest agent action " + action + " failed" + (err == null ? "" : ": " + clip(err));
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static JsonObject parse(String s) {
        if (StringUtils.isBlank(s) || !s.trim().startsWith("{")) {
            return null;
        }
        try {
            return JsonParser.parseString(s).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String clip(String s) {
        return StringUtils.abbreviate(StringUtils.defaultString(Redact.text(s)), MAX_MESSAGE);
    }
}
