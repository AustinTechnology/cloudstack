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
package org.apache.cloudstack.recoverylabs.restore;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** A scripted Proxmox cluster behind the shared {@link PveRest} transport: no network, no real credential. Every call is recorded in {@link #calls}. */
public class FakePve extends PveRest {
    static final ObjectMapper M = new ObjectMapper();
    static final long GIB = 1024L * 1024 * 1024;

    /** Task status answers "running" this many times (a clone in progress). */
    int taskPolls;
    final java.util.Map<Integer, String> pendingNames = new java.util.HashMap<>();

    static class V {
        int vmid;
        String node;
        String name;
        String status = "stopped";
        boolean template;
        String pool;
        String tags = "";
        long maxmem = 4 * GIB;
        long mem;
        Map<String, String> cfg = new LinkedHashMap<>();
    }

    static class Stor {
        String name;
        String node;
        String type;
        long maxdisk;
        long disk;
        String status = "available";
    }

    final List<String> calls = new ArrayList<>();
    final List<V> vms = new ArrayList<>();
    final List<Stor> storages = new ArrayList<>();
    final Map<String, long[]> nodes = new LinkedHashMap<>();
    final java.util.Set<String> offline = new java.util.HashSet<>();
    final Map<String, Map<String, Integer>> perms = new LinkedHashMap<>();
    final Map<String, Boolean> bridgeAware = new LinkedHashMap<>();
    /** Nodes whose vmbr0 is an Open vSwitch bridge (no bridge_vlan_aware flag), as on P3. */
    final Set<String> ovsBridge = new HashSet<>();
    final List<ObjectNode> backupJobs = new ArrayList<>();
    final List<ObjectNode> volumes = new ArrayList<>();
    final java.util.Set<Integer> agentUp = new java.util.HashSet<>();
    final Map<String, String> failures = new LinkedHashMap<>();
    /** a delete leaves the VM in place this many times (the plug-in or the task is slow) */
    int deleteLeavesVm;
    boolean deleteIgnored;

    public static FakePve create() {
        try {
            return new FakePve();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private FakePve() throws GeneralSecurityException {
        super("https://127.0.0.1:1", "lab@pve!rl", "not-a-real-secret", true, 1);
    }

    V addVm(int vmid, String node, String name) {
        V v = new V();
        v.vmid = vmid;
        v.node = node;
        v.name = name;
        vms.add(v);
        return v;
    }

    V vm(int vmid) {
        for (V v : vms) {
            if (v.vmid == vmid) {
                return v;
            }
        }
        return null;
    }

    boolean has(int vmid) {
        return vm(vmid) != null;
    }

    int count(String prefix) {
        int n = 0;
        for (String c : calls) {
            if (c.startsWith(prefix)) {
                n++;
            }
        }
        return n;
    }

    private void record(String method, String path, Map<String, String> params) {
        String line = method + " " + path + (params == null || params.isEmpty() ? "" : " " + params);
        calls.add(line);
        for (Map.Entry<String, String> f : failures.entrySet()) {
            if (line.startsWith(f.getKey())) {
                throw new CloudRuntimeException(f.getValue());
            }
        }
    }

    private static String dec(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private static final Pattern CFG = Pattern.compile("^/nodes/([^/]+)/qemu/(\\d+)/config$");
    private static final Pattern STATUS = Pattern.compile("^/nodes/([^/]+)/qemu/(\\d+)/status/(start|stop)$");
    private static final Pattern VMPATH = Pattern.compile("^/nodes/([^/]+)/qemu/(\\d+)$");
    private static final Pattern CLONE = Pattern.compile("^/nodes/([^/]+)/qemu/(\\d+)/clone$");
    private static final Pattern PING = Pattern.compile("^/nodes/([^/]+)/qemu/(\\d+)/agent/ping$");
    private static final Pattern TASK = Pattern.compile("^/nodes/([^/]+)/tasks/(.+)/status$");
    private static final Pattern NET = Pattern.compile("^/nodes/([^/]+)/network$");
    private static final Pattern CONTENT = Pattern.compile("^/nodes/([^/]+)/storage/([^/]+)/content(?:/(.+))?$");

    @Override
    public JsonNode get(String path, Map<String, String> query) {
        record("GET", path, query);
        if (path.equals("/version")) {
            return M.createObjectNode().put("version", "9.0.3");
        }
        if (path.equals("/cluster/resources")) {
            return resources(query.get("type"));
        }
        if (path.equals("/cluster/backup")) {
            ArrayNode a = M.createArrayNode();
            backupJobs.forEach(a::add);
            return a;
        }
        if (path.equals("/access/permissions")) {
            String p = query.get("path");
            ObjectNode root = M.createObjectNode();
            ObjectNode at = root.putObject(p);
            Map<String, Integer> have = perms.get(p);
            if (have != null) {
                have.forEach(at::put);
            }
            return root;
        }
        if (path.startsWith("/storage/")) {
            String name = dec(path.substring("/storage/".length()));
            for (Stor s : storages) {
                if (s.name.equals(name)) {
                    return M.createObjectNode().put("type", s.type);
                }
            }
            throw new CloudRuntimeException("Proxmox API GET " + path + " failed with HTTP 500");
        }
        Matcher m = CFG.matcher(path);
        if (m.matches()) {
            V v = vm(Integer.parseInt(m.group(2)));
            if (v == null) {
                throw new CloudRuntimeException("Proxmox API GET " + path + " failed with HTTP 500 Configuration file does not exist");
            }
            ObjectNode o = M.createObjectNode();
            v.cfg.forEach(o::put);
            if (!v.tags.isEmpty()) {
                o.put("tags", v.tags);
            }
            return o;
        }
        m = TASK.matcher(path);
        if (m.matches()) {
            if (taskPolls > 0) {
                taskPolls--;
                return M.createObjectNode().put("status", "running");
            }
            pendingNames.forEach((id, n) -> vm(id).name = n);
            pendingNames.clear();
            return M.createObjectNode().put("status", "stopped").put("exitstatus", "OK");
        }
        m = NET.matcher(path);
        if (m.matches()) {
            ArrayNode a = M.createArrayNode();
            Boolean aware = bridgeAware.get(dec(m.group(1)));
            if (ovsBridge.contains(dec(m.group(1)))) {
                a.addObject().put("iface", "vmbr0").put("type", "OVSBridge");
            } else if (aware != null) {
                a.addObject().put("iface", "vmbr0").put("type", "bridge").put("bridge_vlan_aware", aware ? 1 : 0);
            }
            a.addObject().put("iface", "eno1");
            return a;
        }
        m = CONTENT.matcher(path);
        if (m.matches()) {
            ArrayNode a = M.createArrayNode();
            final String storage = dec(m.group(2));
            volumes.stream().filter(v -> v.path("storage").asText().equals(storage)).forEach(a::add);
            return a;
        }
        throw new CloudRuntimeException("FakePve: unscripted GET " + path);
    }

    private JsonNode resources(String type) {
        ArrayNode a = M.createArrayNode();
        if ("vm".equals(type)) {
            for (V v : vms) {
                ObjectNode o = a.addObject();
                o.put("id", "qemu/" + v.vmid).put("type", "qemu").put("vmid", v.vmid).put("node", v.node).put("name", v.name).put("status", v.status)
                        .put("template", v.template ? 1 : 0).put("maxmem", v.maxmem).put("mem", v.mem);
                if (v.pool != null) {
                    o.put("pool", v.pool);
                }
                if (!v.tags.isEmpty()) {
                    o.put("tags", v.tags);
                }
            }
        } else if ("node".equals(type)) {
            nodes.forEach((n, mem) -> a.addObject().put("type", "node").put("node", n).put("status", offline.contains(n) ? "offline" : "online").put("maxmem", mem[0]).put("mem", mem[1]));
        } else if ("storage".equals(type)) {
            for (Stor s : storages) {
                a.addObject().put("type", "storage").put("storage", s.name).put("node", s.node).put("status", s.status).put("maxdisk", s.maxdisk).put("disk", s.disk).put("shared", 0);
            }
        }
        return a;
    }

    @Override
    public JsonNode post(String path, Map<String, String> form) {
        record("POST", path, form);
        Matcher m = STATUS.matcher(path);
        if (m.matches()) {
            V v = vm(Integer.parseInt(m.group(2)));
            v.status = m.group(3).equals("start") ? "running" : "stopped";
            return M.getNodeFactory().textNode("UPID:" + m.group(1) + ":" + m.group(3) + ":" + v.vmid);
        }
        m = CLONE.matcher(path);
        if (m.matches()) {
            V tpl = vm(Integer.parseInt(m.group(2)));
            V c = addVm(Integer.parseInt(form.get("newid")), tpl.node, form.get("name"));
            c.pool = form.get("pool");
            if (taskPolls > 0) {
                // as Proxmox: until the clone task ends the new VM is listed as "VM <id>"
                pendingNames.put(c.vmid, c.name);
                c.name = "VM " + c.vmid;
            }
            c.cfg.putAll(tpl.cfg);
            return M.getNodeFactory().textNode("UPID:" + tpl.node + ":clone:" + c.vmid);
        }
        m = PING.matcher(path);
        if (m.matches()) {
            if (!agentUp.contains(Integer.parseInt(m.group(2)))) {
                throw new CloudRuntimeException("Proxmox API POST " + path + " failed with HTTP 500 QEMU guest agent is not running");
            }
            return M.createObjectNode();
        }
        throw new CloudRuntimeException("FakePve: unscripted POST " + path);
    }

    @Override
    public JsonNode put(String path, Map<String, String> form) {
        record("PUT", path, form);
        if (path.startsWith("/pools/")) {
            V v = vm(Integer.parseInt(form.get("vms")));
            v.pool = dec(path.substring("/pools/".length()));
            return M.createObjectNode();
        }
        Matcher m = CFG.matcher(path);
        if (m.matches()) {
            V v = vm(Integer.parseInt(m.group(2)));
            form.forEach((k, val) -> {
                if (k.equals("tags")) {
                    v.tags = val;
                } else {
                    v.cfg.put(k, val);
                }
            });
            return M.createObjectNode();
        }
        throw new CloudRuntimeException("FakePve: unscripted PUT " + path);
    }

    @Override
    public JsonNode delete(String path, Map<String, String> query) {
        record("DELETE", path, query);
        Matcher m = VMPATH.matcher(path);
        if (m.matches()) {
            int id = Integer.parseInt(m.group(2));
            V v = vm(id);
            if (v != null && v.status.equals("running")) {
                throw new CloudRuntimeException("Proxmox API DELETE " + path + " failed with HTTP 500 VM is running");
            }
            if (deleteLeavesVm > 0) {
                deleteLeavesVm--;
            } else if (!deleteIgnored) {
                vms.remove(v);
            }
            return M.getNodeFactory().textNode("UPID:" + m.group(1) + ":delete:" + id);
        }
        m = CONTENT.matcher(path);
        if (m.matches() && m.group(3) != null) {
            String volid = dec(m.group(3));
            volumes.removeIf(v -> v.path("volid").asText().equals(volid));
            return M.getNodeFactory().textNode("UPID:" + m.group(1) + ":delvol");
        }
        throw new CloudRuntimeException("FakePve: unscripted DELETE " + path);
    }

    void volume(String storage, String volid, Integer vmid) {
        ObjectNode o = M.createObjectNode().put("storage", storage).put("volid", volid).put("format", "raw").put("size", 10 * GIB);
        if (vmid != null) {
            o.put("vmid", vmid);
        }
        volumes.add(o);
    }
}
