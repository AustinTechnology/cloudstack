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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A stand-in for a lab Proxmox cluster, scripted with just what the sandbox lane calls: {@code /cluster/resources}, VM config (read, write, clone,
 * delete), power, tasks and the guest agent. Nothing here is a real PVE: it is the contract this lane relies on, written down as code. A guest is
 * a function from the script it was given to what the agent would answer.
 */
public class FakePve implements PveApi {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static class Vm {
        public String node;
        public int vmid;
        public String name;
        public String status = "stopped";
        public boolean template;
        public final Map<String, String> config = new TreeMap<>();
        public boolean agentUp = true;
        /** Receives the interpreter and stdin of every agent/exec; returns {exit, out, err}. */
        public Function<String[], Object[]> guest = in -> new Object[] {0, "", ""};
    }

    public static class Call {
        public final String method;
        public final String path;
        public final Map<String, String> params;

        Call(String method, String path, Map<String, String> params) {
            this.method = method;
            this.path = path;
            this.params = params == null ? new HashMap<>() : new HashMap<>(params);
        }

        @Override
        public String toString() {
            return method + " " + path + " " + params;
        }
    }

    public final Map<Integer, Vm> vms = new TreeMap<>();
    public final List<Call> calls = new ArrayList<>();
    /** VMIDs whose clone request is refused (as if the id were taken). */
    public final Set<Integer> refuseClone = new HashSet<>();
    /** Task exit status by VMID of the clone, delete or start it belongs to; default OK. */
    public final Map<String, String> taskExit = new HashMap<>();
    public boolean deleteLeavesVm;
    private final Map<Integer, Integer> execPid = new HashMap<>();
    private final Map<Integer, Object[]> execResult = new HashMap<>();
    private int pid = 100;

    public Vm add(String node, int vmid, String name, String status) {
        Vm v = new Vm();
        v.node = node;
        v.vmid = vmid;
        v.name = name;
        v.status = status;
        vms.put(vmid, v);
        return v;
    }

    public Vm template(String node, int vmid, String nic) {
        Vm v = add(node, vmid, "rl-verifier", "stopped");
        v.template = true;
        v.config.put("net0", nic);
        v.config.put("cores", "2");
        return v;
    }

    private static final Pattern VM = Pattern.compile("^/nodes/([^/]+)/qemu/(\\d+)(?:/(.*))?$");
    private static final Pattern TASK = Pattern.compile("^/nodes/([^/]+)/tasks/(.+)/status$");

    private JsonNode obj(Object... kv) {
        ObjectNode n = MAPPER.createObjectNode();
        for (int i = 0; i < kv.length; i += 2) {
            Object v = kv[i + 1];
            if (v instanceof Integer) {
                n.put((String) kv[i], (Integer) v);
            } else {
                n.put((String) kv[i], String.valueOf(v));
            }
        }
        return n;
    }

    private JsonNode upid(String what, int vmid) {
        return MAPPER.getNodeFactory().textNode("UPID:" + what + ":" + vmid);
    }

    private Vm vm(String id, String node) {
        Vm v = vms.get(Integer.parseInt(id));
        if (v == null || !v.node.equals(node)) {
            throw new CloudRuntimeException("Proxmox API failed with HTTP 500 Internal Server Error: Configuration file for VM " + id + " does not exist");
        }
        return v;
    }

    @Override
    public synchronized JsonNode get(String path, Map<String, String> query) {
        calls.add(new Call("GET", path, query));
        if (path.equals("/cluster/resources")) {
            ArrayNode a = MAPPER.createArrayNode();
            for (Vm v : vms.values()) {
                a.add(obj("type", "qemu", "vmid", v.vmid, "node", v.node, "name", v.name, "status", v.status, "template", v.template ? 1 : 0));
            }
            return a;
        }
        Matcher t = TASK.matcher(path);
        if (t.matches()) {
            return obj("status", "stopped", "exitstatus", taskExit.getOrDefault(t.group(2), "OK"));
        }
        Matcher m = VM.matcher(path);
        if (m.matches()) {
            Vm v = vm(m.group(2), m.group(1));
            String tail = m.group(3);
            if ("config".equals(tail)) {
                ObjectNode n = MAPPER.createObjectNode();
                v.config.forEach(n::put);
                n.put("name", v.name);
                return n;
            }
            if ("status/current".equals(tail)) {
                return obj("status", v.status);
            }
            if ("agent/exec-status".equals(tail)) {
                int asked = Integer.parseInt(query.get("pid"));
                Object[] r = execResult.get(asked);
                ObjectNode n = MAPPER.createObjectNode();
                n.put("exited", 1);
                n.put("exitcode", (Integer) r[0]);
                n.put("out-data", (String) r[1]);
                n.put("err-data", (String) r[2]);
                return n;
            }
        }
        throw new IllegalStateException("FakePve: unscripted GET " + path);
    }

    @Override
    public synchronized JsonNode post(String path, Map<String, String> form) {
        calls.add(new Call("POST", path, form));
        Matcher m = VM.matcher(path);
        if (!m.matches()) {
            throw new IllegalStateException("FakePve: unscripted POST " + path);
        }
        Vm v = vm(m.group(2), m.group(1));
        String tail = m.group(3);
        switch (tail) {
            case "clone": {
                int id = Integer.parseInt(form.get("newid"));
                if (refuseClone.contains(id) || vms.containsKey(id)) {
                    throw new CloudRuntimeException("Proxmox API POST " + path + " failed with HTTP 500 Internal Server Error");
                }
                Vm c = add(form.getOrDefault("target", v.node), id, form.get("name"), "stopped");
                c.config.putAll(v.config);
                c.guest = v.guest;
                c.agentUp = v.agentUp;
                return upid("qmclone", id);
            }
            case "status/start":
                v.status = "running";
                return upid("qmstart", v.vmid);
            case "status/stop":
                v.status = "stopped";
                return upid("qmstop", v.vmid);
            case "agent/ping":
                if (!v.agentUp || !"running".equals(v.status)) {
                    throw new CloudRuntimeException("Proxmox API POST " + path + " failed with HTTP 500 QEMU guest agent is not running");
                }
                return MAPPER.createObjectNode();
            case "agent/exec": {
                if (!v.agentUp || !"running".equals(v.status)) {
                    throw new CloudRuntimeException("Proxmox API POST " + path + " failed with HTTP 500 QEMU guest agent is not running");
                }
                int p = ++pid;
                execPid.put(v.vmid, p);
                Object[] r = v.guest.apply(new String[] {form.get("command"), form.get("input-data")});
                execResult.put(p, r);
                return obj("pid", p);
            }
            default:
                throw new IllegalStateException("FakePve: unscripted POST " + path);
        }
    }

    @Override
    public synchronized JsonNode put(String path, Map<String, String> form) {
        calls.add(new Call("PUT", path, form));
        Matcher m = VM.matcher(path);
        if (!m.matches() || !"config".equals(m.group(3))) {
            throw new IllegalStateException("FakePve: unscripted PUT " + path);
        }
        Vm v = vm(m.group(2), m.group(1));
        for (Map.Entry<String, String> e : new LinkedHashMap<>(form).entrySet()) {
            if (e.getKey().equals("delete")) {
                for (String k : e.getValue().split(",")) {
                    v.config.remove(k.trim());
                }
            } else {
                v.config.put(e.getKey(), e.getValue());
            }
        }
        return MAPPER.createObjectNode();
    }

    @Override
    public synchronized JsonNode delete(String path, Map<String, String> query) {
        calls.add(new Call("DELETE", path, query));
        Matcher m = VM.matcher(path);
        if (!m.matches() || m.group(3) != null) {
            throw new IllegalStateException("FakePve: unscripted DELETE " + path);
        }
        Vm v = vm(m.group(2), m.group(1));
        if ("running".equals(v.status)) {
            throw new CloudRuntimeException("Proxmox API DELETE " + path + " failed with HTTP 500: VM is running");
        }
        if (!deleteLeavesVm) {
            vms.remove(v.vmid);
        }
        return upid("qmdestroy", v.vmid);
    }

    public List<Call> callsTo(String method, String pathPart) {
        List<Call> out = new ArrayList<>();
        for (Call c : calls) {
            if (c.method.equals(method) && c.path.contains(pathPart)) {
                out.add(c);
            }
        }
        return out;
    }
}
