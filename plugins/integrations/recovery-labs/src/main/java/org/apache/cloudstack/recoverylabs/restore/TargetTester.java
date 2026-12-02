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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.Redact;
import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The checks of {@code testRecoveryLabTarget} (DESIGN 3.2). Read-only against the Proxmox cluster and the sources. Each check ends in one line with a level:
 * {@code OK}, {@code WARN} (worth knowing, the target still works) or {@code FAIL} (the target is not ready). Checks that the Proxmox API cannot answer are
 * said to be unproven rather than passed: the per-node RBD keyring symlink is a file on each node.
 */
public class TargetTester {
    /** Privileges the lab token needs on {@code /pool/<pool>}. {@code VM.Config.*} is listed as the ones the restore and sandbox lanes use. */
    static final List<String> POOL_PRIVS = Arrays.asList("VM.Allocate", "VM.Config.Disk", "VM.Config.CPU", "VM.Config.Memory", "VM.Config.Network", "VM.Config.Options",
            "VM.PowerMgmt", "VM.Console", "VM.Audit", "VM.GuestAgent.Audit", "VM.GuestAgent.FileRead", "VM.GuestAgent.Unrestricted", "Pool.Allocate");
    static final List<String> STORAGE_PRIVS = Arrays.asList("Datastore.AllocateSpace", "Datastore.Audit");
    static final long STAGING_WARN_GB = 100;

    /** One line of the result. */
    public static class Check {
        public final String level;
        public final String text;

        Check(String level, String text) {
            this.level = level;
            this.text = text;
        }

        @Override
        public String toString() {
            return level + ": " + text;
        }
    }

    public static class Result {
        public final List<Check> checks = new ArrayList<>();
        public final List<String> nodes = new ArrayList<>();

        void ok(String t) {
            checks.add(new Check("OK", t));
        }

        void warn(String t) {
            checks.add(new Check("WARN", t));
        }

        void fail(String t) {
            checks.add(new Check("FAIL", t));
        }

        public boolean ready() {
            return checks.stream().noneMatch(c -> "FAIL".equals(c.level));
        }

        public String text() {
            StringBuilder b = new StringBuilder();
            for (Check c : checks) {
                b.append(c).append('\n');
            }
            return b.toString().trim();
        }
    }

    @Inject
    private PveFactory pves;
    @Inject
    private VeeamFactory veeams;
    @Inject
    private SourceDirectory sources;
    @Inject
    private RestoreSettings settings;

    public TargetTester() {
    }

    public TargetTester(PveFactory pves, VeeamFactory veeams, SourceDirectory sources, RestoreSettings settings) {
        this.pves = pves;
        this.veeams = veeams;
        this.sources = sources;
        this.settings = settings;
    }

    public Result run(TargetRef t) {
        Result r = new Result();
        if (t.kind == TargetKind.KVM) {
            r.fail("A native KVM target needs a phase 1c driver (KvmViaControlService or KvmPublishCopy), which is not proven in the lab yet");
            return r;
        }
        PveRest pve;
        try {
            pve = pves.open(t);
            JsonNode v = pve.get("/version", null);
            r.ok("Proxmox API answers, version " + v.path("version").asText("?"));
        } catch (RuntimeException e) {
            r.fail("The Proxmox API does not answer or refused the token: " + Redact.text(e.getMessage()));
            return r;
        }
        String pool = t.config.get(TargetConfig.POOL);
        String staging = t.config.get(TargetConfig.STAGING_STORAGE);
        String restore = t.config.get(TargetConfig.RESTORE_STORAGE);
        int min = PveLabDriver.min(t);
        int max = PveLabDriver.max(t);
        List<PveOps.Node> nodes;
        List<PveOps.Vm> vms;
        List<PveOps.Storage> storages;
        try {
            nodes = PveOps.nodes(pve);
            vms = PveOps.vms(pve);
            storages = PveOps.storages(pve);
        } catch (RuntimeException e) {
            r.fail("The token cannot read /cluster/resources: " + Redact.text(e.getMessage()));
            return r;
        }
        for (PveOps.Node n : nodes) {
            if (n.online) {
                r.nodes.add(n.name);
            }
        }
        r.checks.add(new Check(r.nodes.isEmpty() ? "FAIL" : "OK", r.nodes.isEmpty() ? "No node of the cluster is online" : r.nodes.size() + " node(s) online: " + String.join(", ", r.nodes)));
        privileges(pve, pool, staging, restore, r);
        poolAndRange(pool, min, max, t.config.get(TargetConfig.TAG), vms, r);
        storage(pve, "Staging", staging, storages, r, true);
        if (restore != null) {
            storage(pve, "Restore", restore, storages, r, false);
        } else if (RestoreConfig.DRIVER_NEWVM.equals(settings.driverKey())) {
            r.fail("The pve-newvm driver is selected but the target has no restore storage");
        }
        template(t.config.get(TargetConfig.VERIFIER_TEMPLATE), vms, r);
        bridges(pve, t.config.get(TargetConfig.BRIDGE), nodes, r);
        veeamKnowsCluster(nodes, r);
        backupScope(pve, pool, min, max, r);
        return r;
    }

    private void privileges(PveRest pve, String pool, String staging, String restore, Result r) {
        try {
            requirePrivs(pve, "/pool/" + pool, POOL_PRIVS, r);
            for (String s : new String[] {staging, restore}) {
                if (s != null) {
                    requirePrivs(pve, "/storage/" + s, STORAGE_PRIVS, r);
                }
            }
            Set<String> root = privs(pve, "/");
            List<String> wide = new ArrayList<>();
            for (String p : root) {
                if (!p.endsWith(".Audit")) {
                    wide.add(p);
                }
            }
            if (wide.isEmpty()) {
                r.ok("The token holds nothing but audit privileges at /");
            } else {
                r.fail("The token holds " + String.join(", ", wide) + " at /: the lab token must be limited to the pool and the lab storages");
            }
        } catch (RuntimeException e) {
            r.warn("The token's privileges could not be read (" + Redact.text(e.getMessage()) + "): not proven");
        }
    }

    private static Set<String> privs(PveRest pve, String path) {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("path", path);
        JsonNode n = pve.get("/access/permissions", q);
        Set<String> out = new HashSet<>();
        JsonNode at = n.has(path) ? n.get(path) : n;
        at.fieldNames().forEachRemaining(f -> {
            if (at.path(f).asInt(0) == 1) {
                out.add(f);
            }
        });
        return out;
    }

    private static void requirePrivs(PveRest pve, String path, List<String> needed, Result r) {
        Set<String> have = privs(pve, path);
        List<String> missing = new ArrayList<>();
        for (String p : needed) {
            if (!have.contains(p)) {
                missing.add(p);
            }
        }
        if (missing.isEmpty()) {
            r.ok("The token has the privileges it needs on " + path);
        } else {
            r.fail("The token lacks " + String.join(", ", missing) + " on " + path);
        }
    }

    private static void poolAndRange(String pool, int min, int max, String tag, List<PveOps.Vm> vms, Result r) {
        List<String> foreign = new ArrayList<>();
        int leftovers = 0;
        for (PveOps.Vm v : vms) {
            boolean marked = pool.equals(v.pool) || PveOps.inRange(v.vmid, min, max) || (tag != null && v.tags.contains(tag));
            if (!marked || v.template && PveOps.prefixed(v.name)) {
                continue;
            }
            if (PveOps.prefixed(v.name)) {
                leftovers++;
            } else {
                foreign.add(v.vmid + " (" + v.name + ")");
            }
        }
        if (!foreign.isEmpty()) {
            r.fail("VM " + String.join(", ", foreign) + " is in pool " + pool + ", tagged or inside VMID range " + min + "-" + max + " but is not a lab VM (name not " + PveOps.PREFIX + "...)");
        } else {
            r.ok("Pool " + pool + " and VMID range " + min + "-" + max + " hold no foreign VM");
        }
        if (leftovers > 0) {
            r.warn(leftovers + " leftover lab VM(s) are on the cluster: see Orphans");
        }
    }

    private static void storage(PveRest pve, String label, String name, List<PveOps.Storage> storages, Result r, boolean staging) {
        if (name == null) {
            r.fail(label + " storage is not set");
            return;
        }
        long best = -1;
        for (PveOps.Storage s : storages) {
            if (name.equals(s.name) && s.available) {
                best = Math.max(best, s.freeGb());
            }
        }
        if (best < 0) {
            r.fail(label + " storage " + name + " is not available on any node");
            return;
        }
        r.checks.add(new Check(staging && best < STAGING_WARN_GB ? "WARN" : "OK", label + " storage " + name + ": " + best + " GiB free"));
        try {
            String type = pve.get("/storage/" + PveOps.enc(name), null).path("type").asText("");
            if (staging && !Arrays.asList("dir", "nfs", "cifs", "cephfs", "glusterfs").contains(type)) {
                r.warn("Staging storage " + name + " is type " + type + ": Instant Recovery needs a file storage that holds qcow2");
            }
            if (!staging && ("rbd".equals(type) || "cephfs".equals(type))) {
                r.warn("Restore storage " + name + " is Ceph: a Veeam restore to it needs the per-node keyring symlink /etc/ceph/ceph.client.<user>.keyring -> "
                        + "/etc/pve/priv/ceph/" + name + ".keyring on every node. The Proxmox API cannot show it, so it is not proven here");
            }
        } catch (RuntimeException e) {
            r.warn("The type of " + label.toLowerCase() + " storage " + name + " could not be read (" + Redact.text(e.getMessage()) + ")");
        }
    }

    private static void template(String template, List<PveOps.Vm> vms, Result r) {
        if (StringUtils.isBlank(template)) {
            r.warn("No verifier template is set: the sandbox lane needs the VMID of rl-verifier");
            return;
        }
        int id;
        try {
            id = Integer.parseInt(template.trim());
        } catch (NumberFormatException e) {
            r.fail("The verifier template " + template + " is not a VMID");
            return;
        }
        PveOps.Vm v = PveOps.find(vms, id);
        if (v == null) {
            r.fail("Verifier template VM " + id + " is not on the cluster");
        } else if (!v.template) {
            r.fail("VM " + id + " (" + v.name + ") is not a template");
        } else {
            r.ok("Verifier template " + id + " (" + v.name + ") is on " + v.node);
        }
    }

    private static void bridges(PveRest pve, String bridge, List<PveOps.Node> nodes, Result r) {
        if (StringUtils.isBlank(bridge)) {
            r.warn("No lab bridge is set");
            return;
        }
        List<String> bad = new ArrayList<>();
        int checked = 0;
        for (PveOps.Node n : nodes) {
            if (!n.online) {
                continue;
            }
            checked++;
            try {
                boolean found = false;
                boolean aware = false;
                for (JsonNode i : pve.get("/nodes/" + PveOps.enc(n.name) + "/network", null)) {
                    if (bridge.equals(i.path("iface").asText())) {
                        found = true;
                        // an Open vSwitch bridge passes every VLAN tag a port sets (P3's vmbr2); only a Linux bridge has the flag
                        aware = i.path("bridge_vlan_aware").asInt(0) == 1 || "OVSBridge".equals(i.path("type").asText());
                    }
                }
                if (!found) {
                    bad.add(n.name + " has no bridge " + bridge);
                } else if (!aware) {
                    bad.add(n.name + " bridge " + bridge + " is not VLAN-aware");
                }
            } catch (RuntimeException e) {
                bad.add(n.name + " network unreadable (" + Redact.text(e.getMessage()) + ")");
            }
        }
        if (bad.isEmpty()) {
            r.ok("Bridge " + bridge + " is VLAN-aware on " + checked + " node(s)");
        } else {
            r.fail(String.join("; ", bad));
        }
    }

    private void veeamKnowsCluster(List<PveOps.Node> nodes, Result r) {
        List<SourceRef> vbrs = new ArrayList<>();
        for (SourceRef s : sources.all()) {
            if (s.kind == SourceKind.VBR) {
                vbrs.add(s);
            }
        }
        if (vbrs.isEmpty()) {
            r.warn("No VBR source is configured, so whether the Veeam plug-in lists this cluster was not checked");
            return;
        }
        for (SourceRef s : vbrs) {
            try {
                VeeamApi api = veeams.open(s);
                Set<String> known = new HashSet<>();
                for (JsonNode c : api.clusters()) {
                    for (JsonNode n : api.nodes(c.path("id").asText())) {
                        known.add(n.path("name").asText().toLowerCase());
                    }
                }
                List<String> missing = new ArrayList<>();
                for (PveOps.Node n : nodes) {
                    if (n.online && !known.contains(n.name.toLowerCase())) {
                        missing.add(n.name);
                    }
                }
                if (missing.size() == nodes.size() && !nodes.isEmpty()) {
                    r.fail("The Veeam Proxmox plug-in of " + s.name + " lists none of this cluster's nodes");
                } else if (!missing.isEmpty()) {
                    r.warn("The Veeam Proxmox plug-in of " + s.name + " does not list node(s) " + String.join(", ", missing));
                } else {
                    r.ok("The Veeam Proxmox plug-in of " + s.name + " lists all " + nodes.size() + " node(s)");
                }
            } catch (RuntimeException e) {
                r.warn("The Veeam Proxmox plug-in of " + s.name + " could not be asked (" + Redact.text(e.getMessage()) + ")");
            }
        }
    }

    /** Q10: a backup job whose scope can include the lab pool would back up the lab VMs. Proxmox jobs here, Veeam plug-in jobs through each source. */
    private void backupScope(PveRest pve, String pool, int min, int max, Result r) {
        List<String> hits = new ArrayList<>();
        try {
            for (JsonNode j : pve.get("/cluster/backup", null)) {
                if (j.path("enabled").asInt(1) == 0) {
                    continue;
                }
                String id = j.path("id").asText("?");
                if (j.path("all").asInt(0) == 1) {
                    hits.add("Proxmox backup job " + id + " backs up all guests");
                } else if (j.path("pool").asText("").equals(pool) || Arrays.asList(j.path("pool").asText("").split(",")).contains(pool)) {
                    hits.add("Proxmox backup job " + id + " backs up pool " + pool);
                } else {
                    for (String s : j.path("vmid").asText("").split(",")) {
                        try {
                            if (PveOps.inRange(Integer.parseInt(s.trim()), min, max)) {
                                hits.add("Proxmox backup job " + id + " names VMID " + s.trim() + " of the lab range");
                            }
                        } catch (NumberFormatException e) {
                            // an empty or non-numeric entry names no lab VM
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            r.warn("Proxmox backup jobs could not be read (" + Redact.text(e.getMessage()) + "): whether one can include pool " + pool + " is not proven");
        }
        for (SourceRef s : sources.all()) {
            if (s.kind != SourceKind.VBR) {
                continue;
            }
            try {
                for (JsonNode j : veeams.open(s).jobs()) {
                    JsonNode objs = j.path("includes").has("objects") ? j.path("includes").path("objects") : j.path("settings").path("includes").path("objects");
                    for (JsonNode o : objs) {
                        String type = o.path("type").asText();
                        if ("Pool".equals(type) && pool.equals(o.path("id").asText())) {
                            hits.add("Veeam job " + j.path("name").asText("?") + " of " + s.name + " includes pool " + pool);
                        } else if ("Cluster".equals(type) || "Node".equals(type)) {
                            hits.add("Veeam job " + j.path("name").asText("?") + " of " + s.name + " includes a whole " + type.toLowerCase() + ", which includes pool " + pool);
                        }
                    }
                }
            } catch (RuntimeException e) {
                r.warn("The Veeam jobs of " + s.name + " could not be read (" + Redact.text(e.getMessage()) + ")");
            }
        }
        if (hits.isEmpty()) {
            r.ok("No Proxmox or Veeam backup job scope was found that can include pool " + pool);
        } else {
            for (String h : hits) {
                r.warn(h + ": lab VMs could be backed up (and a restored lab VM would get a backup of its own)");
            }
        }
    }
}
