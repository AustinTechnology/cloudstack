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

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The Proxmox side shared by the drivers that put a lab VM on a Proxmox target: the handle's keys, finding the VM, power on, the guest-agent heartbeat,
 * the VMID and node choice, and History lines. The handle is plain strings so a driver can rebuild its view from it.
 */
public abstract class PveLabDriver implements RestoreDriver, Ordered {
    private static final Logger LOG = LogManager.getLogger(PveLabDriver.class);

    // keys of RestoreHandle.state
    public static final String K_TARGET = "targetId";
    public static final String K_SOURCE = "sourceId";
    public static final String K_VMID = "vmid";
    public static final String K_NODE = "node";
    public static final String K_NAME = "labName";
    public static final String K_RP = "restorePoint";
    public static final String K_RUN = "runUuid";
    public static final String K_STARTED = "startedMs";
    public static final String K_PLUGIN_STATE = "plugin.state";
    public static final String K_PLUGIN_RESULT = "plugin.result";
    public static final String K_PLUGIN_MESSAGE = "plugin.message";
    public static final String K_MARKED = "marked";

    @Inject
    protected TargetCatalog catalog;
    @Inject
    protected PveFactory pves;
    @Inject
    protected RestoreSettings settings;
    @Inject
    protected VmidAllocator vmids;
    @Inject
    protected RestoreCleanup cleanup;
    @Autowired(required = false)
    protected HistoryService history;

    protected Pause pause = Pause.REAL;
    protected long pollMillis = 2000;
    protected int pollTries = 60;

    /** Tests set the collaborators and a pause that does not sleep. */
    public void wire(TargetCatalog catalog, PveFactory pves, RestoreSettings settings, VmidAllocator vmids, RestoreCleanup cleanup, HistoryService history,
            Pause pause) {
        this.catalog = catalog;
        this.cleanup = cleanup;
        this.pves = pves;
        this.settings = settings;
        this.vmids = vmids;
        this.history = history;
        this.pause = pause;
        this.pollMillis = 0;
        this.pollTries = 3;
    }

    // ---- helpers ----

    protected static int intOf(TargetRef t, String key, int dflt) {
        String v = t.config.get(key);
        try {
            return v == null ? dflt : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return dflt;
        }
    }

    protected static int min(TargetRef t) {
        return intOf(t, TargetConfig.VMID_MIN, 990000);
    }

    protected static int max(TargetRef t) {
        return intOf(t, TargetConfig.VMID_MAX, 990999);
    }

    protected TargetRef targetOf(RestoreHandle h) {
        String id = h.state.get(K_TARGET);
        TargetRef t = id == null ? null : catalog.find(Long.parseLong(id));
        if (t == null) {
            throw new CloudRuntimeException("The target of this restore no longer exists");
        }
        return t;
    }

    protected static int vmidOf(RestoreHandle h) {
        return Integer.parseInt(h.state.get(K_VMID));
    }

    /** The lab VM on the cluster, or null; keeps the handle's node current. */
    protected PveOps.Vm locate(PveRest pve, RestoreHandle h) {
        PveOps.Vm vm = PveOps.find(PveOps.vms(pve), vmidOf(h));
        if (vm != null) {
            h.state.put(K_NODE, vm.node);
        }
        return vm;
    }

    /** The node with the most free RAM that has the storage available, or any online node when no storage is named. */
    protected String selectNode(PveRest pve, String storage) {
        List<PveOps.Node> nodes = PveOps.nodes(pve);
        List<PveOps.Storage> storages = storage == null ? null : PveOps.storages(pve);
        PveOps.Node best = null;
        for (PveOps.Node n : nodes) {
            if (!n.online) {
                continue;
            }
            if (storages != null) {
                boolean has = false;
                for (PveOps.Storage s : storages) {
                    has |= storage.equals(s.name) && n.name.equals(s.node) && s.available;
                }
                if (!has) {
                    continue;
                }
            }
            if (best == null || n.maxMemMb - n.memMb > best.maxMemMb - best.memMb) {
                best = n;
            }
        }
        if (best == null) {
            throw new CloudRuntimeException(storage == null ? "No Proxmox node is online" : "No online Proxmox node has storage " + storage + " available");
        }
        return best.name;
    }

    protected int allocateVmid(TargetRef target, PveRest pve) {
        Set<Integer> used = new HashSet<>();
        for (PveOps.Vm v : PveOps.vms(pve)) {
            used.add(v.vmid);
        }
        return vmids.allocate(target.id, used, min(target), max(target));
    }

    protected void note(RestoreHandle h, String text) {
        LOG.info("Recovery Labs restore {}: {}", h.state.get(K_NAME), text);
        String run = h.state.get(K_RUN);
        if (history != null && run != null) {
            try {
                history.record("run", run, "RESTORE", getClass().getSimpleName() + ": " + StringUtils.abbreviate(text, 500), null);
            } catch (RuntimeException e) {
                LOG.debug("History not written: {}", e.getMessage());
            }
        }
    }

    protected static void plugin(RestoreHandle h, String state, String result, String message) {
        putOrRemove(h, K_PLUGIN_STATE, state);
        putOrRemove(h, K_PLUGIN_RESULT, result);
        putOrRemove(h, K_PLUGIN_MESSAGE, message == null ? null : StringUtils.abbreviate(message, 400));
    }

    private static void putOrRemove(RestoreHandle h, String k, String v) {
        if (v == null) {
            h.state.remove(k);
        } else {
            h.state.put(k, v);
        }
    }

    // ---- RestoreDriver parts every Proxmox driver shares ----

    @Override
    public void powerOn(RestoreHandle h) {
        PveRest pve = pves.open(targetOf(h));
        PveOps.Vm vm = locate(pve, h);
        if (vm == null) {
            throw new CloudRuntimeException("Lab VM " + h.state.get(K_VMID) + " is not on the cluster");
        }
        PveOps.powerOn(pve, vm, pause);
    }

    @Override
    public boolean heartbeat(RestoreHandle h) {
        PveRest pve = pves.open(targetOf(h));
        PveOps.Vm vm = locate(pve, h);
        if (vm == null || !vm.running()) {
            return false;
        }
        try {
            pve.post("/nodes/" + PveOps.enc(vm.node) + "/qemu/" + vm.vmid + "/agent/ping", new java.util.LinkedHashMap<>());
            return true;
        } catch (CloudRuntimeException e) {
            return false;
        }
    }

    @Override
    public LabVmRef vm(RestoreHandle h) {
        TargetRef t = targetOf(h);
        PveRest pve = pves.open(t);
        PveOps.Vm vm = locate(pve, h);
        LabVmRef ref = new LabVmRef();
        ref.node = vm == null ? h.state.get(K_NODE) : vm.node;
        ref.vmid = h.state.get(K_VMID);
        ref.name = h.state.get(K_NAME);
        ref.attrs.put("driver", h.driverKey);
        ref.attrs.put("target", t.name);
        ref.attrs.put("restorePoint", String.valueOf(h.state.get(K_RP)));
        // The evidence collector writes its rbd_clone/worker_mount write-ahead rows only when it knows the run.
        if (h.state.get(K_RUN) != null) {
            ref.attrs.put("run.uuid", h.state.get(K_RUN));
        }
        for (String k : new String[] {K_PLUGIN_STATE, K_PLUGIN_RESULT, K_PLUGIN_MESSAGE}) {
            if (h.state.get(k) != null) {
                ref.attrs.put(k, h.state.get(k));
            }
        }
        if (vm != null) {
            JsonNode cfg = PveOps.config(pve, vm.node, vm.vmid);
            ref.disks.addAll(PveOps.diskVolumes(cfg));
        }
        return ref;
    }

    @Override
    public int getOrder() {
        return 100;
    }
}
