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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * What the restore lane asks of a Proxmox cluster, over the shared {@link PveRest}: the guest, node and storage lists of {@code /cluster/resources},
 * tasks, the lab markers (pool, tag, VMID range, name prefix), NIC isolation and the guarded delete. Static helpers: no state.
 */
public final class PveOps {
    public static final String PREFIX = "rl-";
    private static final Pattern NIC = Pattern.compile("^net\\d+$");
    private static final Pattern DISK = Pattern.compile("^(scsi|virtio|sata|ide|efidisk|tpmstate)\\d+$");
    private static final long MIB = 1024L * 1024L;
    private static final long GIB = 1024L * MIB;

    private PveOps() {
    }

    /** A guest of {@code /cluster/resources}. */
    public static class Vm {
        public int vmid;
        public String node;
        public String name;
        public String status;
        public boolean template;
        public String pool;
        public Set<String> tags = new LinkedHashSet<>();
        public long maxMemMb;
        public long memMb;

        public boolean running() {
            return "running".equals(status);
        }
    }

    public static class Node {
        public String name;
        public boolean online;
        public long maxMemMb;
        public long memMb;
    }

    public static class Storage {
        public String name;
        public String node;
        public boolean available;
        public long maxBytes;
        public long usedBytes;
        public boolean shared;

        public long freeGb() {
            return Math.max(0, maxBytes - usedBytes) / GIB;
        }
    }

    /** One volume of a storage's content. */
    public static class Volume {
        public String volid;
        public String name;
        public Integer vmid;
        public String format;
        public long sizeBytes;
    }

    public static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static Map<String, String> q(String k, String v) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(k, v);
        return m;
    }

    // ---- reads ----

    public static List<Vm> vms(PveRest pve) {
        List<Vm> out = new ArrayList<>();
        for (JsonNode n : pve.get("/cluster/resources", q("type", "vm"))) {
            String type = n.path("type").asText();
            if (!"qemu".equals(type) && !"lxc".equals(type)) {
                continue;
            }
            Vm v = new Vm();
            v.vmid = n.path("vmid").asInt();
            v.node = n.path("node").asText(null);
            v.name = n.path("name").asText(null);
            v.status = n.path("status").asText(null);
            v.template = n.path("template").asInt(0) == 1;
            v.pool = n.path("pool").asText(null);
            v.maxMemMb = n.path("maxmem").asLong(0) / MIB;
            v.memMb = n.path("mem").asLong(0) / MIB;
            for (String t : n.path("tags").asText("").split("[;, ]")) {
                if (!t.isEmpty()) {
                    v.tags.add(t);
                }
            }
            out.add(v);
        }
        return out;
    }

    public static Vm find(List<Vm> vms, int vmid) {
        for (Vm v : vms) {
            if (v.vmid == vmid) {
                return v;
            }
        }
        return null;
    }

    public static List<Node> nodes(PveRest pve) {
        List<Node> out = new ArrayList<>();
        for (JsonNode n : pve.get("/cluster/resources", q("type", "node"))) {
            if (!"node".equals(n.path("type").asText())) {
                continue;
            }
            Node x = new Node();
            x.name = n.path("node").asText();
            x.online = "online".equals(n.path("status").asText());
            x.maxMemMb = n.path("maxmem").asLong(0) / MIB;
            x.memMb = n.path("mem").asLong(0) / MIB;
            out.add(x);
        }
        return out;
    }

    public static List<Storage> storages(PveRest pve) {
        List<Storage> out = new ArrayList<>();
        for (JsonNode n : pve.get("/cluster/resources", q("type", "storage"))) {
            if (!"storage".equals(n.path("type").asText())) {
                continue;
            }
            Storage s = new Storage();
            s.name = n.path("storage").asText();
            s.node = n.path("node").asText(null);
            s.available = "available".equals(n.path("status").asText());
            s.maxBytes = n.path("maxdisk").asLong(0);
            s.usedBytes = n.path("disk").asLong(0);
            s.shared = n.path("shared").asInt(0) == 1;
            out.add(s);
        }
        return out;
    }

    public static JsonNode config(PveRest pve, String node, int vmid) {
        return pve.get("/nodes/" + enc(node) + "/qemu/" + vmid + "/config", null);
    }

    public static List<Volume> volumes(PveRest pve, String node, String storage) {
        List<Volume> out = new ArrayList<>();
        for (JsonNode n : pve.get("/nodes/" + enc(node) + "/storage/" + enc(storage) + "/content", q("content", "images"))) {
            Volume v = new Volume();
            v.volid = n.path("volid").asText();
            v.name = v.volid.contains("/") ? v.volid.substring(v.volid.lastIndexOf('/') + 1) : v.volid.substring(v.volid.indexOf(':') + 1);
            v.vmid = n.has("vmid") ? n.path("vmid").asInt() : null;
            v.format = n.path("format").asText(null);
            v.sizeBytes = n.path("size").asLong(0);
            out.add(v);
        }
        return out;
    }

    /** The disk volumes of a VM config ({@code storage:volume}, no cdrom), in key order. */
    public static List<String> diskVolumes(JsonNode config) {
        List<String> out = new ArrayList<>();
        config.fieldNames().forEachRemaining(k -> {
            if (DISK.matcher(k).matches()) {
                String v = config.path(k).asText();
                if (!v.contains("media=cdrom") && !v.startsWith("none")) {
                    out.add(v.contains(",") ? v.substring(0, v.indexOf(',')) : v);
                }
            }
        });
        return out;
    }

    /** {@code ctime} of the config's {@code meta} line, or null. */
    public static Instant createdOf(JsonNode config) {
        Matcher m = Pattern.compile("ctime=(\\d+)").matcher(config.path("meta").asText(""));
        return m.find() ? Instant.ofEpochSecond(Long.parseLong(m.group(1))) : null;
    }

    // ---- markers ----

    public static boolean inRange(int vmid, int min, int max) {
        return vmid >= min && vmid <= max;
    }

    public static boolean prefixed(String name) {
        return name != null && name.startsWith(PREFIX);
    }

    // ---- writes ----

    /** Waits for a task and fails when it did not end OK. */
    public static void waitTask(PveRest pve, String node, String upid, Pause pause, long pollMs, int tries) {
        if (StringUtils.isBlank(upid) || !upid.startsWith("UPID:")) {
            return;
        }
        for (int i = 0; i < tries; i++) {
            JsonNode st = pve.get("/nodes/" + enc(node) + "/tasks/" + enc(upid) + "/status", null);
            if ("stopped".equals(st.path("status").asText())) {
                String exit = st.path("exitstatus").asText("");
                if (!"OK".equals(exit) && !exit.startsWith("WARNINGS")) {
                    throw new CloudRuntimeException("Proxmox task failed: " + StringUtils.abbreviate(exit, 200));
                }
                return;
            }
            pause.sleep(pollMs);
        }
        throw new CloudRuntimeException("Proxmox task " + upid + " did not finish in time");
    }

    /** True when the task is finished OK, false while it runs; throws when it failed. */
    public static boolean taskDone(PveRest pve, String node, String upid) {
        if (StringUtils.isBlank(upid) || !upid.startsWith("UPID:")) {
            return true;
        }
        JsonNode st = pve.get("/nodes/" + enc(node) + "/tasks/" + enc(upid) + "/status", null);
        if (!"stopped".equals(st.path("status").asText())) {
            return false;
        }
        String exit = st.path("exitstatus").asText("");
        if (!"OK".equals(exit) && !exit.startsWith("WARNINGS")) {
            throw new CloudRuntimeException("Proxmox task failed: " + StringUtils.abbreviate(exit, 200));
        }
        return true;
    }

    /**
     * Puts the lab markers on a VM (pool, tag, onboot=0) and makes sure every NIC is disconnected ({@code link_down=1}). Idempotent.
     * @return the NIC keys that had to be disconnected here (empty when Veeam had already done it)
     */
    public static List<String> markAndIsolate(PveRest pve, Vm vm, String pool, String tag) {
        if (!pool.equals(vm.pool)) {
            Map<String, String> f = new LinkedHashMap<>();
            f.put("vms", String.valueOf(vm.vmid));
            pve.put("/pools/" + enc(pool), f);
        }
        JsonNode cfg = config(pve, vm.node, vm.vmid);
        Set<String> tags = new LinkedHashSet<>();
        for (String t : cfg.path("tags").asText("").split("[;, ]")) {
            if (!t.isEmpty()) {
                tags.add(t);
            }
        }
        Map<String, String> change = new LinkedHashMap<>();
        if (tags.add(tag)) {
            change.put("tags", String.join(";", tags));
        }
        if (!"0".equals(cfg.path("onboot").asText("0"))) {
            change.put("onboot", "0");
        }
        List<String> fixed = new ArrayList<>();
        cfg.fieldNames().forEachRemaining(k -> {
            if (NIC.matcher(k).matches() && !cfg.path(k).asText().contains("link_down=1")) {
                change.put(k, cfg.path(k).asText() + ",link_down=1");
                fixed.add(k);
            }
        });
        if (!change.isEmpty()) {
            pve.put("/nodes/" + enc(vm.node) + "/qemu/" + vm.vmid + "/config", change);
        }
        return fixed;
    }

    public static void powerOn(PveRest pve, Vm vm, Pause pause) {
        JsonNode upid = pve.post("/nodes/" + enc(vm.node) + "/qemu/" + vm.vmid + "/status/start", new LinkedHashMap<>());
        waitTask(pve, vm.node, upid.asText(null), pause, 1000, 120);
    }

    /**
     * Deletes a lab VM and reads the delete back. Refuses (throws) a VM outside the target's VMID range or whose name does not start with {@code rl-}:
     * an id collision must never delete somebody else's guest. A VM that is not there is already gone.
     * @return true when the VM is verified gone
     */
    public static boolean destroyLabVm(PveRest pve, int vmid, int min, int max, Pause pause, long pollMs, int tries) {
        Vm vm = find(vms(pve), vmid);
        if (vm == null) {
            return true;
        }
        if (!inRange(vmid, min, max)) {
            throw new CloudRuntimeException("Refusing to delete VM " + vmid + ": outside the lab VMID range " + min + "-" + max);
        }
        if (!prefixed(vm.name)) {
            throw new CloudRuntimeException("Refusing to delete VM " + vmid + " (" + vm.name + "): its name does not start with " + PREFIX);
        }
        if (vm.running()) {
            JsonNode upid = pve.post("/nodes/" + enc(vm.node) + "/qemu/" + vmid + "/status/stop", new LinkedHashMap<>());
            waitTask(pve, vm.node, upid.asText(null), pause, pollMs, tries);
        }
        Map<String, String> del = new LinkedHashMap<>();
        del.put("purge", "1");
        del.put("destroy-unreferenced-disks", "1");
        JsonNode upid = pve.delete("/nodes/" + enc(vm.node) + "/qemu/" + vmid, del);
        waitTask(pve, vm.node, upid.asText(null), pause, pollMs, tries);
        for (int i = 0; i < tries; i++) {
            if (find(vms(pve), vmid) == null) {
                return true;
            }
            pause.sleep(pollMs);
        }
        return false;
    }
}
