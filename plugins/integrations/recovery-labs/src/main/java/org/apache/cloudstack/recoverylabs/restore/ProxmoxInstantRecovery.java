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
import java.util.List;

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
 * {@code pve-ir}, the phase 1a default (DESIGN 5.1): the Veeam Proxmox plug-in's {@code instantRecovery} with {@code restoreToOriginal=false}, a new
 * {@code targetVmId} from the lab range, {@code targetVmName=rl-...}, {@code powerOnVmAfterRestore=false}, {@code disconnectNetworksAfterRestore=true} and
 * the disks on the target's staging storage. The VM runs from the backup through Veeam's vPower NFS; nothing is copied. Teardown stops the session and never
 * migrates. New-VM Instant Recovery with power-on false is unproven (G3): the plug-in's state and message are kept in the handle and in History.
 */
public class ProxmoxInstantRecovery extends VeeamPveDriver {
    public static final String KEY = "pve-ir";
    @Override
    public String key() {
        return KEY;
    }

    @Override
    public int getOrder() {
        return 20;
    }

    @Override
    public Readiness ready(SourceRef source, TargetRef target) {
        List<String> why = new ArrayList<>();
        String staging = target.config.get(TargetConfig.STAGING_STORAGE);
        if (StringUtils.isBlank(staging)) {
            why.add("Target " + target.name + " has no staging storage for Instant Recovery");
        }
        checkBasics(source, target, why);
        if (staging != null && why.isEmpty()) {
            try {
                boolean there = false;
                for (PveOps.Storage s : PveOps.storages(pves.open(target))) {
                    there |= staging.equals(s.name) && s.available;
                }
                if (!there) {
                    why.add("Staging storage " + staging + " is not available on any node of " + target.name);
                }
            } catch (RuntimeException e) {
                why.add("Cannot read the storage of " + target.name + ": " + e.getMessage());
            }
        }
        return verdict(why);
    }

    @Override
    public RestoreHandle start(RestoreRequest rq) {
        TargetRef target = rq.target;
        SourceRef source = rq.source;
        String staging = target.config.get(TargetConfig.STAGING_STORAGE);
        if (StringUtils.isBlank(staging)) {
            throw new CloudRuntimeException("Target " + target.name + " has no staging storage");
        }
        PveRest pve = pves.open(target);
        VeeamApi veeam = veeams.open(source);
        String objectId = backupObjectId(veeam, source, rq.vm.backupObjectRef);
        String node = selectNode(pve, staging);
        String nodeId = veeamNodeId(veeam, node);
        JsonNode meta = veeam.restorePointMetadata(rq.point.id);
        DiskMap disks = diskMap(meta, staging);
        long free = -1;
        for (JsonNode st : veeam.instantRecoveryStorage(nodeId)) {
            if (staging.equals(st.path("id").asText())) {
                free = st.path("freeSpace").asLong(0);
            }
        }
        if (free < 0) {
            throw new CloudRuntimeException("Node " + node + " has no storage " + staging + " that Veeam can run an Instant Recovery from");
        }
        long needed = (long) Math.ceil(disks.totalBytes * 0.2);
        if (free < needed) {
            throw new CloudRuntimeException(String.format("Instant Recovery needs %d GiB free on %s of node %s (20 percent of the disks), which has %d GiB", needed >> 30,
                    staging, node, free >> 30));
        }
        String sourceVmId = sourceVmId(veeam, objectId);
        int vmid = allocateVmid(target, pve);
        long pveRow = rq.log.intend(rq.run, ResourceKind.PVE_VM, "pve:" + target.id + ":" + vmid);
        long nameRow = rq.log.intend(rq.run, ResourceKind.VEEAM_IR_SESSION, "ir:" + source.id + ":" + rq.labVmName);
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("sourceVmId", sourceVmId).put("targetVmClusterId", nodeId).put("targetVmId", String.valueOf(vmid)).put("targetVmName", rq.labVmName)
                .put("sourceVmName", meta.path("name").asText(rq.labVmName)).put("restoreToOriginal", false).put("forceDeleteExistingVm", false)
                .put("restorePointId", rq.point.id).put("powerOnVmAfterRestore", false).put("disconnectNetworksAfterRestore", true)
                .put("reason", "Austin Cloud Recovery Labs run " + rq.run.id);
        body.set("diskSettings", disks.settings);
        addNetworkAdapters(body, meta, target);
        String session;
        try {
            session = veeam.startInstantRecovery(body);
        } catch (RuntimeException e) {
            vmids.release(target.id, vmid);
            if (e.getMessage() != null && e.getMessage().contains("failed with HTTP 4")) {
                // Veeam refused the request: nothing was created, so the intents can be closed
                rq.log.deleted(nameRow);
                rq.log.deleted(pveRow);
            }
            throw e;
        }
        rq.log.created(pveRow);
        long sessionRow = rq.log.intend(rq.run, ResourceKind.VEEAM_IR_SESSION, "irs:" + source.id + ":" + session);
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
        note(h, "Instant Recovery session " + session + " started for restore point " + rq.point.id + " as VM " + vmid + " on " + node
                + " (staging " + staging + ", " + (disks.totalBytes >> 30) + " GiB of disks)");
        return h;
    }

    @Override
    public RestoreStatus poll(RestoreHandle h) {
        long started = Long.parseLong(h.state.getOrDefault(K_STARTED, "0"));
        if (System.currentTimeMillis() - started > settings.restoreTimeoutMinutes() * 60_000L) {
            return new RestoreStatus(RestoreStatus.State.TIMED_OUT, "Instant Recovery session " + h.sessionId + " did not publish the VM in "
                    + settings.restoreTimeoutMinutes() + " minutes (plug-in: " + h.state.getOrDefault(K_PLUGIN_STATE, "no answer") + ")");
        }
        VbrRestClient.Session ir;
        try {
            ir = veeams.open(sourceOf(h.state.get(K_SOURCE))).instantRecoverySession(h.sessionId);
        } catch (CloudRuntimeException e) {
            return new RestoreStatus(RestoreStatus.State.RUNNING, "session not readable this time: " + e.getMessage());
        }
        String before = h.state.get(K_PLUGIN_STATE) + "/" + h.state.get(K_PLUGIN_RESULT);
        plugin(h, ir.state, ir.result, ir.message);
        if (!before.equals(ir.state + "/" + ir.result)) {
            note(h, "plug-in reports state " + ir.state + ", result " + ir.result + (ir.message == null ? "" : ", " + ir.message));
        }
        if ("Failed".equalsIgnoreCase(ir.result) || "Stopped".equalsIgnoreCase(ir.state)) {
            return new RestoreStatus(RestoreStatus.State.FAILED, "Instant Recovery session " + h.sessionId + " is " + ir.state + " " + StringUtils.defaultString(ir.result)
                    + (ir.message == null ? "" : ": " + ir.message));
        }
        TargetRef target = targetOf(h);
        PveRest pve = pves.open(target);
        PveOps.Vm vm = locate(pve, h);
        if (vm == null) {
            if ("Finished".equalsIgnoreCase(ir.state)) {
                return new RestoreStatus(RestoreStatus.State.FAILED, "Instant Recovery session " + h.sessionId + " finished but VM " + h.state.get(K_VMID) + " is not on the cluster");
            }
            return new RestoreStatus(RestoreStatus.State.RUNNING, "waiting for the VM to appear");
        }
        if (!"1".equals(h.state.get(K_MARKED))) {
            try {
                List<String> fixed = PveOps.markAndIsolate(pve, vm, target.config.get(TargetConfig.POOL), target.config.get(TargetConfig.TAG));
                h.state.put(K_MARKED, "1");
                note(h, "VM " + vm.vmid + " (" + vm.name + ") is on " + vm.node + ", " + vm.status + (fixed.isEmpty() ? "" : "; disconnected " + fixed) + "; pool, tag and onboot=0 set");
            } catch (RuntimeException e) {
                return new RestoreStatus(RestoreStatus.State.FAILED, "VM " + vm.vmid + " exists but could not be marked as a lab VM: " + e.getMessage());
            }
        }
        return new RestoreStatus(RestoreStatus.State.COMPLETED, "VM " + vm.vmid + " on " + vm.node + " runs from the backup, " + vm.status + " at " + Instant.now());
    }

    @Override
    public void teardown(RestoreHandle h) {
        long targetId = Long.parseLong(h.state.get(K_TARGET));
        int vmid = vmidOf(h);
        boolean stopped = false;
        try {
            stopped = cleanup.stopIr(Long.parseLong(h.state.get(K_SOURCE)), h.sessionId);
        } finally {
            if (stopped) {
                cleanup.waitVmGone(targetId, vmid);
            }
            boolean gone = cleanup.destroyVm(targetId, vmid);
            vmids.release(targetId, vmid);
            note(h, "teardown: session " + (stopped ? "stopped" : "NOT confirmed stopped") + ", VM " + vmid + (gone ? " gone" : " NOT gone"));
        }
    }
}
