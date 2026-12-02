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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Readiness;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreStatus;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * {@code pve-newvm}, the fallback (DESIGN 5.1): an entire-VM restore as a new VM through the plug-in's {@code restorePoints/restore} onto the target's restore
 * storage, powered off with disconnected NICs. It copies every disk, so it is slower and needs room: pick it with {@code recoverylabs.restore.driver}. A restore
 * to an external-Ceph RBD storage needs the per-node keyring symlink (CS-RECON 2.2); the plug-in fails the session at the hypervisor without it, while the API
 * answers 202 - the Proxmox API cannot show the symlink, so {@code testRecoveryLabTarget} only warns. The request shape is the one lab-tried on 25 Nov
 * (api-findings.md); the {@code targetVmId} it carries here is not.
 */
public class ProxmoxRestoreNewVm extends VeeamPveDriver {
    public static final String KEY = "pve-newvm";
    private final Map<String, RestoreRequest> inFlight = new ConcurrentHashMap<>();

    @Override
    public String key() {
        return KEY;
    }

    @Override
    public int getOrder() {
        return 30;
    }

    @Override
    public Readiness ready(SourceRef source, TargetRef target) {
        List<String> why = new ArrayList<>();
        String restore = target.config.get(TargetConfig.RESTORE_STORAGE);
        if (StringUtils.isBlank(restore)) {
            why.add("Target " + target.name + " has no restore storage for a full restore");
        }
        checkBasics(source, target, why);
        return verdict(why);
    }

    @Override
    public RestoreHandle start(RestoreRequest rq) {
        TargetRef target = rq.target;
        SourceRef source = rq.source;
        String storage = target.config.get(TargetConfig.RESTORE_STORAGE);
        if (StringUtils.isBlank(storage)) {
            throw new CloudRuntimeException("Target " + target.name + " has no restore storage");
        }
        PveRest pve = pves.open(target);
        VeeamApi veeam = veeams.open(source);
        String objectId = backupObjectId(veeam, source, rq.vm.backupObjectRef);
        String node = selectNode(pve, storage);
        String nodeId = veeamNodeId(veeam, node);
        JsonNode meta = veeam.restorePointMetadata(rq.point.id);
        DiskMap disks = diskMap(meta, storage);
        long free = -1;
        for (PveOps.Storage s : PveOps.storages(pve)) {
            if (storage.equals(s.name) && node.equals(s.node) && s.available) {
                free = s.maxBytes - s.usedBytes;
            }
        }
        if (free < disks.totalBytes) {
            throw new CloudRuntimeException(String.format("A full restore needs %d GiB on %s of node %s, which has %d GiB free", disks.totalBytes >> 30, storage, node,
                    Math.max(0, free) >> 30));
        }
        String sourceVmId = sourceVmId(veeam, objectId);
        int vmid = allocateVmid(target, pve);
        long pveRow = rq.log.intend(rq.run, ResourceKind.PVE_VM, "pve:" + target.id + ":" + vmid);
        long nameRow = rq.log.intend(rq.run, ResourceKind.VEEAM_RESTORE_SESSION, "rs:" + source.id + ":" + rq.labVmName);
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("sourceVmId", sourceVmId).put("targetVmClusterId", nodeId).put("targetVmId", String.valueOf(vmid)).put("targetVmName", rq.labVmName)
                .put("restoreToOriginal", false).put("restorePointId", rq.point.id).put("storageContainerId", storage).put("powerOnVmAfterRestore", false)
                .put("disconnectNetworksAfterRestore", true).put("reason", "Austin Cloud Recovery Labs run " + rq.run.id);
        addNetworkAdapters(body, meta, target);
        String session;
        try {
            session = veeam.startRestore(body);
        } catch (RuntimeException e) {
            vmids.release(target.id, vmid);
            if (e.getMessage() != null && e.getMessage().contains("failed with HTTP 4")) {
                rq.log.deleted(nameRow);
                rq.log.deleted(pveRow);
            }
            throw e;
        }
        rq.log.created(pveRow);
        long sessionRow = rq.log.intend(rq.run, ResourceKind.VEEAM_RESTORE_SESSION, "rss:" + source.id + ":" + session);
        rq.log.created(sessionRow);
        rq.log.deleted(nameRow);
        RestoreHandle h = new RestoreHandle();
        h.driverKey = KEY;
        h.sessionId = session;
        h.vmRef = String.valueOf(vmid);
        h.state.put(K_TARGET, String.valueOf(target.id));
        h.state.put(K_SOURCE, String.valueOf(source.id));
        h.state.put(K_VMID, String.valueOf(vmid));
        h.state.put(K_NODE, node);
        h.state.put(K_NAME, rq.labVmName);
        h.state.put(K_RP, rq.point.id);
        h.state.put(K_RUN, rq.run.uuid);
        h.state.put(K_STARTED, String.valueOf(System.currentTimeMillis()));
        inFlight.put(session, rq);
        note(h, "restore session " + session + " started for restore point " + rq.point.id + " as VM " + vmid + " on " + node + " (storage " + storage + ", "
                + (disks.totalBytes >> 30) + " GiB of disks)");
        return h;
    }

    @Override
    public RestoreStatus poll(RestoreHandle h) {
        long started = Long.parseLong(h.state.getOrDefault(K_STARTED, "0"));
        if (System.currentTimeMillis() - started > settings.restoreTimeoutMinutes() * 60_000L) {
            return new RestoreStatus(RestoreStatus.State.TIMED_OUT, "Restore session " + h.sessionId + " did not finish in " + settings.restoreTimeoutMinutes() + " minutes");
        }
        VbrRestClient.Session s;
        try {
            s = veeams.open(sourceOf(h.state.get(K_SOURCE))).restoreSession(h.sessionId);
        } catch (CloudRuntimeException e) {
            return new RestoreStatus(RestoreStatus.State.RUNNING, "session not readable this time: " + e.getMessage());
        }
        String before = h.state.get(K_PLUGIN_STATE) + "/" + h.state.get(K_PLUGIN_RESULT);
        plugin(h, s.state, s.result, s.message);
        if (!before.equals(s.state + "/" + s.result)) {
            note(h, "plug-in reports state " + s.state + ", result " + s.result + (s.message == null ? "" : ", " + s.message));
        }
        if (!"Finished".equalsIgnoreCase(s.state) && !"Failed".equalsIgnoreCase(s.result)) {
            return new RestoreStatus(RestoreStatus.State.RUNNING, "restoring");
        }
        if (!"Success".equalsIgnoreCase(s.result) && !"Warning".equalsIgnoreCase(s.result)) {
            return new RestoreStatus(RestoreStatus.State.FAILED, "Restore session " + h.sessionId + " ended " + StringUtils.defaultString(s.result) + (s.message == null ? "" : ": " + s.message));
        }
        TargetRef target = targetOf(h);
        PveRest pve = pves.open(target);
        PveOps.Vm vm = locate(pve, h);
        if (vm == null) {
            vm = adoptByName(pve, h, target);
        }
        if (vm == null) {
            return new RestoreStatus(RestoreStatus.State.FAILED, "Restore session " + h.sessionId + " finished but no VM " + h.state.get(K_NAME) + " is on the cluster");
        }
        if (!"1".equals(h.state.get(K_MARKED))) {
            try {
                List<String> fixed = PveOps.markAndIsolate(pve, vm, target.config.get(TargetConfig.POOL), target.config.get(TargetConfig.TAG));
                h.state.put(K_MARKED, "1");
                note(h, "VM " + vm.vmid + " (" + vm.name + ") restored on " + vm.node + (fixed.isEmpty() ? "" : "; disconnected " + fixed) + "; pool, tag and onboot=0 set");
            } catch (RuntimeException e) {
                return new RestoreStatus(RestoreStatus.State.FAILED, "VM " + vm.vmid + " exists but could not be marked as a lab VM: " + e.getMessage());
            }
        }
        return new RestoreStatus(RestoreStatus.State.COMPLETED, "VM " + vm.vmid + " restored on " + vm.node);
    }

    /** The plug-in may ignore {@code targetVmId} and take the next free id: find the VM by name and track it, if it is inside the lab range. */
    private PveOps.Vm adoptByName(PveRest pve, RestoreHandle h, TargetRef target) {
        for (PveOps.Vm v : PveOps.vms(pve)) {
            if (h.state.get(K_NAME).equals(v.name) && PveOps.inRange(v.vmid, min(target), max(target))) {
                RestoreRequest rq = inFlight.get(h.sessionId);
                if (rq == null) {
                    return null;
                }
                long row = rq.log.intend(rq.run, ResourceKind.PVE_VM, "pve:" + target.id + ":" + v.vmid);
                rq.log.created(row);
                vmids.reserve(target.id, v.vmid);
                note(h, "the plug-in used VMID " + v.vmid + " instead of " + h.state.get(K_VMID) + "; tracking it");
                h.state.put(K_VMID, String.valueOf(v.vmid));
                h.vmRef = String.valueOf(v.vmid);
                return v;
            }
        }
        return null;
    }

    @Override
    public void teardown(RestoreHandle h) {
        long targetId = Long.parseLong(h.state.get(K_TARGET));
        int vmid = vmidOf(h);
        try {
            cleanup.stopRestore(Long.parseLong(h.state.get(K_SOURCE)), h.sessionId);
        } finally {
            boolean gone = cleanup.destroyVm(targetId, vmid);
            vmids.release(targetId, vmid);
            inFlight.remove(h.sessionId);
            note(h, "teardown: VM " + vmid + (gone ? " gone" : " NOT gone"));
        }
    }
}
