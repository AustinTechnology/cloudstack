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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VmSpec;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;

/** A small world for the driver tests: one Proxmox cluster, one VBR, one target, one source, all scripted. */
public class Fixture {
    static final long GIB = 1024L * 1024 * 1024;

    /** The resource log, with the rows it was asked to write. */
    public static class FakeLog implements ResourceLog {
        final List<String> events = new ArrayList<>();
        final Map<Long, String[]> rows = new HashMap<>();
        private long next = 1;

        @Override
        public long intend(RunRef run, ResourceKind kind, String extRef) {
            long id = next++;
            rows.put(id, new String[] {kind.db(), extRef, "intended"});
            events.add("intend " + kind.db() + " " + extRef);
            return id;
        }

        @Override
        public void created(long id) {
            rows.get(id)[2] = "created";
            events.add("created " + rows.get(id)[1]);
        }

        @Override
        public void deleted(long id) {
            rows.get(id)[2] = "deleted";
            events.add("deleted " + rows.get(id)[1]);
        }

        @Override
        public void failed(long id, String why) {
            rows.get(id)[2] = "failed";
            events.add("failed " + rows.get(id)[1]);
        }

        String state(String extRef) {
            for (String[] r : rows.values()) {
                if (r[1].equals(extRef)) {
                    return r[2];
                }
            }
            return null;
        }
    }

    /** Mutable settings. */
    public static class FakeSettings implements RestoreSettings {
        String driver = RestoreConfig.DRIVER_IR;
        boolean labClone;
        boolean cc;
        int minutes = 30;

        @Override
        public String driverKey() {
            return driver;
        }

        @Override
        public boolean labCloneEnabled() {
            return labClone;
        }

        @Override
        public boolean ccRecoveryEnabled() {
            return cc;
        }

        @Override
        public int restoreTimeoutMinutes() {
            return minutes;
        }
    }

    final FakePve pve = FakePve.create();
    final FakeVeeam veeam = new FakeVeeam();
    final FakeSettings settings = new FakeSettings();
    final FakeLog log = new FakeLog();
    final List<String> history = new ArrayList<>();
    final TargetRef target = new TargetRef();
    final SourceRef source = new SourceRef();
    final Map<Long, TargetRef> targets = new HashMap<>();
    final Map<Long, SourceRef> sourceMap = new HashMap<>();
    final VmidAllocator vmids = new VmidAllocator();
    final TargetCatalog catalog = new TargetCatalog() {
        @Override
        public TargetRef find(long id) {
            return targets.get(id);
        }

        @Override
        public List<TargetRef> list() {
            return new ArrayList<>(targets.values());
        }

        @Override
        public TargetCapacity capacity(TargetRef t) {
            return null;
        }
    };
    final SourceDirectory sources = new SourceDirectory() {
        @Override
        public SourceRef find(long id) {
            return sourceMap.get(id);
        }

        @Override
        public SourceRef findByUuid(String uuid) {
            return sourceMap.values().stream().filter(s -> uuid.equals(s.uuid)).findFirst().orElse(null);
        }

        @Override
        public List<SourceRef> all() {
            return new ArrayList<>(sourceMap.values());
        }
    };
    final PveFactory pves = t -> pve;
    final VeeamFactory veeams = s -> veeam;
    final HistoryService historyService = (type, uuid, event, text, user) -> history.add(type + " " + uuid + " " + event + " " + text);
    final RestoreCleanup cleanup = new RestoreCleanup(catalog, sources, pves, veeams, Pause.NONE);
    final RunRef run = new RunRef(42, "run-uuid-42", 5, 2, null, "manual", false);

    Fixture() {
        target.id = 7;
        target.uuid = "target-uuid";
        target.name = "P3-Cluster03 labs";
        target.kind = TargetKind.PROXMOX;
        target.config.put(TargetConfig.PVE_API, "https://p3-hv03.example:8006");
        target.config.put(TargetConfig.PVE_TOKEN_ID, "lab@pve!rl");
        target.config.put(TargetConfig.PVE_TOKEN_SECRET, "not-a-real-secret");
        target.config.put(TargetConfig.POOL, "recoverylabs");
        target.config.put(TargetConfig.VMID_MIN, "990000");
        target.config.put(TargetConfig.VMID_MAX, "990999");
        target.config.put(TargetConfig.TAG, "recoverylabs");
        target.config.put(TargetConfig.BRIDGE, "vmbr0");
        target.config.put(TargetConfig.STAGING_STORAGE, "veeam-restore");
        target.config.put(TargetConfig.RESTORE_STORAGE, "p0.hdd");
        target.config.put(TargetConfig.VERIFIER_TEMPLATE, "9000");
        targets.put(target.id, target);
        source.id = 3;
        source.uuid = "source-uuid";
        source.name = "p2-vbr01";
        source.kind = SourceKind.VBR;
        source.url = "https://p2-vbr01.example:9419";
        source.username = "svc";
        source.password = "not-a-real-password";
        sourceMap.put(source.id, source);

        pve.nodes.put("p3-hv03", new long[] {128 * GIB, 28 * GIB});
        pve.nodes.put("p3-hv05", new long[] {64 * GIB, 10 * GIB});
        for (String n : new String[] {"p3-hv03", "p3-hv05"}) {
            FakePve.Stor s = new FakePve.Stor();
            s.name = "veeam-restore";
            s.node = n;
            s.type = "dir";
            s.maxdisk = 2000 * GIB;
            s.disk = 500 * GIB;
            pve.storages.add(s);
            FakePve.Stor r = new FakePve.Stor();
            r.name = "p0.hdd";
            r.node = n;
            r.type = "rbd";
            r.maxdisk = 100000 * GIB;
            r.disk = 40000 * GIB;
            pve.storages.add(r);
            pve.bridgeAware.put(n, true);
        }
        FakePve.V web = pve.addVm(101, "p3-hv05", "web01");
        web.pool = "Cascade";
        web.status = "running";
        FakePve.V tpl = pve.addVm(9000, "p3-hv03", "rl-verifier");
        tpl.template = true;
        pve.perms.put("/pool/recoverylabs", privs("VM.Allocate", "VM.Config.Disk", "VM.Config.CPU", "VM.Config.Memory", "VM.Config.Network", "VM.Config.Options", "VM.PowerMgmt",
                "VM.Console", "VM.Audit", "VM.GuestAgent.Audit", "VM.GuestAgent.FileRead", "VM.GuestAgent.Unrestricted", "Pool.Allocate"));
        pve.perms.put("/storage/veeam-restore", privs("Datastore.AllocateSpace", "Datastore.Audit"));
        pve.perms.put("/storage/p0.hdd", privs("Datastore.AllocateSpace", "Datastore.Audit"));
        pve.perms.put("/", privs("Sys.Audit", "VM.Audit"));

        veeam.points.add(FakeVeeam.point("rp-1", "2026-11-25T16:03:00+08:00"));
        veeam.points.add(FakeVeeam.point("rp-3", "2026-12-01T22:00:00+08:00"));
        veeam.points.add(FakeVeeam.point("rp-2", "2026-11-30T22:00:00+08:00"));
        // Veeam creates the VM on the cluster some time after the call: the test lets it appear when the call is made
        veeam.onStart = body -> {
            FakePve.V v = pve.addVm(Integer.parseInt(body.path("targetVmId").asText()), "p3-hv03", body.path("targetVmName").asText());
            v.cfg.put("scsi0", "veeam-restore:" + v.vmid + "/vm-" + v.vmid + "-disk-0.qcow2,size=100G");
            v.cfg.put("net0", "virtio=AA:BB:CC:DD:EE:FF,bridge=vmbr0,firewall=1");
            v.cfg.put("meta", "creation-qemu=9.0.2,ctime=1764626400");
        };
        veeam.onStop = () -> {
            for (FakePve.V v : new ArrayList<>(pve.vms)) {
                if (v.name != null && v.name.startsWith("rl-") && !v.template) {
                    pve.vms.remove(v);
                }
            }
        };
    }

    static Map<String, Integer> privs(String... names) {
        Map<String, Integer> m = new java.util.LinkedHashMap<>();
        for (String n : names) {
            m.put(n, 1);
        }
        return m;
    }

    PveRest pveClient() {
        return pve;
    }

    <D extends PveLabDriver> D wire(D d) {
        d.wire(catalog, pves, settings, vmids, cleanup, historyService, Pause.NONE);
        if (d instanceof VeeamPveDriver) {
            ((VeeamPveDriver) d).wireVeeam(sources, veeams);
        }
        return d;
    }

    VmSpec vmSpec(String ref) {
        VmSpec v = new VmSpec();
        v.name = "dg-claude01";
        v.backupObjectRef = ref;
        return v;
    }

    RestoreRequest request(String objectRef, String restorePoint, String labName) {
        RestoreRequest rq = new RestoreRequest();
        rq.run = run;
        rq.source = source;
        rq.target = target;
        rq.vm = vmSpec(objectRef);
        rq.point = new RestorePointRef(restorePoint, java.time.Instant.parse("2026-12-01T14:00:00Z"), objectRef);
        rq.labVmName = labName;
        rq.log = log;
        return rq;
    }
}
