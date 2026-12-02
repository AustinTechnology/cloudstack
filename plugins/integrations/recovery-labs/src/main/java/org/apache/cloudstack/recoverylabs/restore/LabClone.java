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

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Readiness;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreStatus;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VmSpec;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * {@code lab-clone}, test only: clones a template VM of the target instead of restoring from Veeam, so the lab acceptance (L1) on the nested lab Proxmox
 * can run the whole engine with no VBR. A job VM's backup object reference is the template's VMID ({@code 9001} or {@code vmid:9001}) and the "restore
 * point" is the template itself. It supports every Proxmox target while {@code recoverylabs.restore.labclone.enabled} is true (default false) and is
 * ordered before the real drivers, so enabling it in production would shadow them: the setting says so.
 */
public class LabClone extends PveLabDriver {
    public static final String KEY = "lab-clone";

    @Override
    public String key() {
        return KEY;
    }

    @Override
    public int getOrder() {
        return 10;
    }

    @Override
    public boolean supports(SourceKind source, TargetKind target, BackupPlatform platform) {
        return settings.labCloneEnabled() && target == TargetKind.PROXMOX;
    }

    /** @return the template VMID the reference names, or -1 */
    static int templateOf(String ref) {
        if (ref == null) {
            return -1;
        }
        String s = ref.startsWith("vmid:") ? ref.substring(5) : ref;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public Readiness ready(SourceRef source, TargetRef target) {
        List<String> why = new ArrayList<>();
        try {
            pves.open(target).get("/version", null);
        } catch (RuntimeException e) {
            why.add("Proxmox API of " + target.name + " does not answer: " + e.getMessage());
        }
        return why.isEmpty() ? Readiness.ok() : new Readiness(false, why);
    }

    @Override
    public RestorePointRef resolve(SourceRef source, VmSpec vm, String policy) {
        int template = templateOf(vm.backupObjectRef);
        return template < 0 ? null : new RestorePointRef("clone:" + template, Instant.now(), vm.backupObjectRef);
    }

    @Override
    public RestoreHandle start(RestoreRequest rq) {
        TargetRef target = rq.target;
        int template = templateOf(rq.vm.backupObjectRef);
        PveRest pve = pves.open(target);
        PveOps.Vm tpl = template < 0 ? null : PveOps.find(PveOps.vms(pve), template);
        if (tpl == null || !tpl.template) {
            throw new CloudRuntimeException("VM " + rq.vm.backupObjectRef + " is not a template on " + target.name);
        }
        int vmid = allocateVmid(target, pve);
        long row = rq.log.intend(rq.run, ResourceKind.PVE_VM, "pve:" + target.id + ":" + vmid);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("newid", String.valueOf(vmid));
        f.put("name", rq.labVmName);
        f.put("full", "1");
        if (target.config.get(TargetConfig.POOL) != null) {
            f.put("pool", target.config.get(TargetConfig.POOL));
        }
        JsonNode upid;
        try {
            upid = pve.post("/nodes/" + PveOps.enc(tpl.node) + "/qemu/" + template + "/clone", f);
        } catch (RuntimeException e) {
            vmids.release(target.id, vmid);
            if (e.getMessage() != null && e.getMessage().contains("failed with HTTP 4")) {
                rq.log.deleted(row);
            }
            throw e;
        }
        rq.log.created(row);
        RestoreHandle h = new RestoreHandle();
        h.driverKey = KEY;
        h.sessionId = upid.asText("");
        h.vmRef = String.valueOf(vmid);
        h.state.put(K_TARGET, String.valueOf(target.id));
        h.state.put(K_VMID, String.valueOf(vmid));
        h.state.put(K_NODE, tpl.node);
        h.state.put(K_NAME, rq.labVmName);
        h.state.put(K_RP, rq.point.id);
        h.state.put(K_RUN, rq.run.uuid);
        h.state.put(K_STARTED, String.valueOf(System.currentTimeMillis()));
        note(h, "cloning template " + template + " as VM " + vmid + " on " + tpl.node + " (test driver, no Veeam restore)");
        return h;
    }

    @Override
    public RestoreStatus poll(RestoreHandle h) {
        long started = Long.parseLong(h.state.getOrDefault(K_STARTED, "0"));
        if (System.currentTimeMillis() - started > settings.restoreTimeoutMinutes() * 60_000L) {
            return new RestoreStatus(RestoreStatus.State.TIMED_OUT, "The clone did not finish in " + settings.restoreTimeoutMinutes() + " minutes");
        }
        TargetRef target = targetOf(h);
        PveRest pve = pves.open(target);
        try {
            if (!PveOps.taskDone(pve, h.state.get(K_NODE), h.sessionId)) {
                return new RestoreStatus(RestoreStatus.State.RUNNING, "cloning");
            }
        } catch (CloudRuntimeException e) {
            return new RestoreStatus(RestoreStatus.State.FAILED, e.getMessage());
        }
        PveOps.Vm vm = locate(pve, h);
        if (vm == null) {
            return new RestoreStatus(RestoreStatus.State.FAILED, "The clone task finished but VM " + h.state.get(K_VMID) + " is not on the cluster");
        }
        if (!"1".equals(h.state.get(K_MARKED))) {
            try {
                List<String> fixed = PveOps.markAndIsolate(pve, vm, target.config.get(TargetConfig.POOL), target.config.get(TargetConfig.TAG));
                h.state.put(K_MARKED, "1");
                note(h, "clone " + vm.vmid + " ready on " + vm.node + (fixed.isEmpty() ? "" : "; disconnected " + fixed));
            } catch (RuntimeException e) {
                return new RestoreStatus(RestoreStatus.State.FAILED, "VM " + vm.vmid + " exists but could not be marked as a lab VM: " + e.getMessage());
            }
        }
        return new RestoreStatus(RestoreStatus.State.COMPLETED, "VM " + vm.vmid + " cloned on " + vm.node);
    }

    /**
     * A clone still in progress is listed as "VM &lt;id&gt;" and holds the clone lock, so the delete refuses it (L1: a cancel during RESTORING left both
     * VMs and quarantined the VLAN). Wait for the clone task first, at most as long as a restore may take.
     */
    private void waitForClone(RestoreHandle h) {
        try {
            PveRest pve = pves.open(targetOf(h));
            long until = System.currentTimeMillis() + settings.restoreTimeoutMinutes() * 60_000L;
            while (!PveOps.taskDone(pve, h.state.get(K_NODE), h.sessionId) && System.currentTimeMillis() < until) {
                pause.sleep(pollMillis);
            }
        } catch (RuntimeException e) {
            note(h, "teardown: the clone task could not be read (" + e.getMessage() + ")");
        }
    }

    @Override
    public void teardown(RestoreHandle h) {
        waitForClone(h);
        long targetId = Long.parseLong(h.state.get(K_TARGET));
        int vmid = vmidOf(h);
        boolean gone = cleanup.destroyVm(targetId, vmid);
        vmids.release(targetId, vmid);
        note(h, "teardown: VM " + vmid + (gone ? " gone" : " NOT gone"));
    }
}
