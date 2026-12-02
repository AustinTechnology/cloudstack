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

import java.util.List;

import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * What the restore lane needs from a VBR and its Proxmox plug-in. {@link RestoreVbrClient} is the production implementation, a copy of core's
 * {@code VbrRestClient} transport with the calls the restore lane adds; tests use a scripted fake. The plug-in's own API is not documented for third
 * parties: every shape here was read from the Web UI client and the P0 probes (VEEAM-API-CONTRACT.md) and is proven only where DESIGN section 15 says so.
 */
public interface VeeamApi {
    /** One session of the plug-in's {@code sessions} list. */
    class PluginSession {
        public String id;
        public String name;
        public String description;
        public String type;
        public String state;
        public String result;
        public String status;
    }

    /** The public REST restore points of a backup object, any order. */
    List<VbrRestClient.RestorePoint> restorePoints(String backupObjectId);

    /** The public REST backup object ({@code id}, {@code objectId} = the VM's SMBIOS UUID, {@code name}, {@code platformName}). */
    JsonNode backupObject(String backupObjectId);

    List<JsonNode> backupObjects();

    /** The name of a backup, {@code <tenant job>\<vm> Backup} for a Cloud Connect copy. */
    String backupName(String backupId);

    /** Disks (id, busType, index, size, isCdrom, storageContainerId), the node (subClusterId, subClusterName) and the name of a restore point. */
    JsonNode restorePointMetadata(String restorePointId);

    JsonNode clusters();

    JsonNode nodes(String clusterId);

    /** Storage of a node that Instant Recovery can run disks from: id, freeSpace. */
    JsonNode instantRecoveryStorage(String nodeId);

    /** The plug-in inventory id {@code <smbios uuid>:<vmid>} of the VM with this SMBIOS UUID, or null when Veeam does not list it. */
    String inventoryVmId(String smbiosUuid);

    /** Starts an Instant Recovery; returns the id of its session. */
    String startInstantRecovery(ObjectNode body);

    VbrRestClient.Session instantRecoverySession(String sessionId);

    /** Stops publishing: Veeam removes the Instant Recovery VM. Never migrates. */
    void stopInstantRecoverySession(String sessionId);

    /** Starts an entire-VM restore as a new VM; returns the id of its session. */
    String startRestore(ObjectNode body);

    /** A plug-in session: state Finished when done, result Success, Warning or Failed. */
    VbrRestClient.Session restoreSession(String sessionId);

    void stopSession(String sessionId);

    List<PluginSession> sessions(int limit);

    /** The plug-in's jobs, with their scope. */
    JsonNode jobs();

    /** The ids of the repositories of this VBR. */
    List<String> repositoryIds();

    void rescanRepositories(List<String> repositoryIds);

    /** Removes a Data Integration publish (phase 1c). */
    void unpublish(String mountId);

    boolean publishExists(String mountId);
}
