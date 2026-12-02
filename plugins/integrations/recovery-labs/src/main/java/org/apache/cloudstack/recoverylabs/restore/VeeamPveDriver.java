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
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Readiness;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VmSpec;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** The Veeam side shared by the two Proxmox drivers that restore from a VBR: restore point choice, Veeam's ids for the VM and the node, and the disk map. */
public abstract class VeeamPveDriver extends PveLabDriver {
    private static final java.util.Map<String, String> BUS_PREFIX = java.util.Map.of("Virtio", "virtio", "Scsi", "scsi", "Sata", "sata", "Ide", "ide", "Efi", "efidisk");

    @Inject
    protected SourceDirectory sources;
    @Inject
    protected VeeamFactory veeams;

    public void wireVeeam(SourceDirectory sources, VeeamFactory veeams) {
        this.sources = sources;
        this.veeams = veeams;
    }

    /** The configured driver (recoverylabs.restore.driver) among the two Veeam drivers; a vbr source, or a cc_recovery one once phase 1b is switched on. */
    @Override
    public boolean supports(SourceKind source, TargetKind target, BackupPlatform platform) {
        if (!key().equals(settings.driverKey()) || target != TargetKind.PROXMOX || platform != BackupPlatform.PROXMOX) {
            return false;
        }
        return source == SourceKind.VBR || (source == SourceKind.CC_RECOVERY && settings.ccRecoveryEnabled());
    }

    protected SourceRef sourceOf(String id) {
        SourceRef s = id == null ? null : sources.find(Long.parseLong(id));
        if (s == null) {
            throw new CloudRuntimeException("The source of this restore no longer exists");
        }
        return s;
    }

    /** The VBR backup object id of a job VM; a Cloud Connect copy is rescanned and resolved first (phase 1b). */
    protected String backupObjectId(VeeamApi api, SourceRef source, String ref) {
        if (source.kind == SourceKind.CC_RECOVERY || CcRecovery.isCcRef(ref)) {
            if (!settings.ccRecoveryEnabled()) {
                throw new CloudRuntimeException("Restoring from a Cloud Connect recovery VBR is phase 1b and is switched off (recoverylabs.restore.ccrecovery.enabled)");
            }
            String id = CcRecovery.isCcRef(ref) ? CcRecovery.resolve(api, ref) : ref;
            if (id == null) {
                throw new CloudRuntimeException("The recovery VBR holds no backup object for " + ref);
            }
            return id;
        }
        return ref;
    }

    @Override
    public RestorePointRef resolve(SourceRef source, VmSpec vm, String policy) {
        VeeamApi api = veeams.open(source);
        String objectId = backupObjectId(api, source, vm.backupObjectRef);
        return RestorePolicy.pick(api.restorePoints(objectId), policy, objectId, Instant.now());
    }

    /** Veeam's inventory id {@code <smbios uuid>:<vmid>} of the backed-up VM. */
    protected String sourceVmId(VeeamApi api, String backupObjectId) {
        JsonNode o = api.backupObject(backupObjectId);
        String uuid = o.path("objectId").asText(null);
        if (StringUtils.isBlank(uuid)) {
            throw new CloudRuntimeException("Veeam returned no object id (SMBIOS UUID) for backup object " + backupObjectId);
        }
        String id = api.inventoryVmId(uuid);
        if (id == null) {
            throw new CloudRuntimeException("The Veeam Proxmox plug-in's inventory does not list the VM " + o.path("name").asText(uuid)
                    + " (deleted VMs are not restorable from here yet; rescan the inventory if it is new)");
        }
        return id;
    }

    /** Veeam's id of a Proxmox node, found by name across the plug-in's clusters. */
    protected static String veeamNodeId(VeeamApi api, String nodeName) {
        for (JsonNode c : api.clusters()) {
            for (JsonNode n : api.nodes(c.path("id").asText())) {
                if (nodeName.equalsIgnoreCase(n.path("name").asText())) {
                    return n.path("id").asText();
                }
            }
        }
        throw new CloudRuntimeException("The Veeam Proxmox plug-in does not list the Proxmox node " + nodeName);
    }

    /** Result of the disk map: the {@code diskSettings} array and the total size in bytes. */
    protected static class DiskMap {
        public final ArrayNode settings = JsonNodeFactory.instance.arrayNode();
        public long totalBytes;
    }

    protected static DiskMap diskMap(JsonNode meta, String storageContainerId) {
        DiskMap m = new DiskMap();
        for (JsonNode disk : meta.path("disks")) {
            String prefix = BUS_PREFIX.get(disk.path("busType").asText());
            if (prefix == null || disk.path("isCdrom").asBoolean(false)) {
                continue;
            }
            m.settings.addObject().put("diskId", disk.path("id").asText()).put("busType", disk.path("busType").asText()).put("index", disk.path("index").asInt())
                    .put("storageContainerId", storageContainerId);
            m.totalBytes += disk.path("size").asLong(0);
        }
        if (m.settings.isEmpty()) {
            throw new CloudRuntimeException("The restore point lists no disk this restore can use");
        }
        return m;
    }

    /**
     * The adapter map of a restore as a new VM: each original adapter (by MAC) goes to the target's lab bridge, so a restored VM never names a production
     * network. The NICs are disconnected anyway ({@code disconnectNetworksAfterRestore}); the tag is set later by the sandbox lane.
     */
    protected static void addNetworkAdapters(ObjectNode body, JsonNode meta, TargetRef target) {
        String bridge = target.config.get(TargetConfig.BRIDGE);
        ArrayNode nics = body.putArray("networkAdapters");
        for (JsonNode nic : meta.path("networkAdapters")) {
            nics.addObject().put("originalMacAddress", nic.path("macAddress").asText()).put("value", bridge == null ? nic.path("networkName").asText() : bridge);
        }
    }

    /** Proxmox answers and Veeam's plug-in answer must both be there before a run starts: shared by both drivers' {@code ready}. */
    protected void checkBasics(SourceRef source, TargetRef target, List<String> why) {
        try {
            pves.open(target).get("/version", null);
        } catch (RuntimeException e) {
            why.add("Proxmox API of " + target.name + " does not answer: " + e.getMessage());
        }
        if (source.kind == SourceKind.CC_RECOVERY && !settings.ccRecoveryEnabled()) {
            why.add("Cloud Connect recovery sources are phase 1b and switched off");
        }
        try {
            JsonNode clusters = veeams.open(source).clusters();
            if (clusters.size() == 0) {
                why.add("The Veeam Proxmox plug-in of " + source.name + " lists no Proxmox cluster");
            }
        } catch (RuntimeException e) {
            why.add("The Veeam Proxmox plug-in of " + source.name + " does not answer: " + e.getMessage());
        }
    }

    protected static Readiness verdict(List<String> why) {
        return why.isEmpty() ? Readiness.ok() : new Readiness(false, why);
    }
}
