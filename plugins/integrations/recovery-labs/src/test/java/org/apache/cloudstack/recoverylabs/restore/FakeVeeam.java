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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** A scripted VBR and Veeam Proxmox plug-in. Nothing here talks to a real server; the shapes follow VEEAM-API-CONTRACT.md and the Web UI client. */
public class FakeVeeam implements VeeamApi {
    static final ObjectMapper M = new ObjectMapper();
    static final long GIB = 1024L * 1024 * 1024;

    final List<String> calls = new ArrayList<>();
    final List<VbrRestClient.RestorePoint> points = new ArrayList<>();
    ObjectNode object = M.createObjectNode().put("id", "bo-1").put("objectId", "11111111-2222-3333-4444-555555555555").put("name", "dg-claude01").put("platformName", "ProxmoxVE");
    ObjectNode metadata = M.createObjectNode();
    final ArrayNode clusters = M.createArrayNode();
    final java.util.Map<String, ArrayNode> nodes = new java.util.HashMap<>();
    final ArrayNode irStorage = M.createArrayNode();
    String inventoryId = "11111111-2222-3333-4444-555555555555:101";
    ObjectNode lastIrBody;
    ObjectNode lastRestoreBody;
    RuntimeException startFailure;
    Consumer<ObjectNode> onStart;
    Runnable onStop;
    VbrRestClient.Session ir = session("Running", null);
    VbrRestClient.Session restore = session("Working", null);
    boolean irGone;
    final Set<String> stopped = new HashSet<>();
    private int irCount;
    private int restoreCount;
    final List<PluginSession> sessions = new ArrayList<>();
    final ArrayNode jobs = M.createArrayNode();
    final Set<String> published = new HashSet<>();
    final List<JsonNode> backupObjects = new ArrayList<>();
    final java.util.Map<String, String> backupNames = new java.util.HashMap<>();
    List<String> repositories = new ArrayList<>();
    RuntimeException clustersFailure;

    static VbrRestClient.Session session(String state, String result) {
        VbrRestClient.Session s = new VbrRestClient.Session();
        s.id = "sess-1";
        s.state = state;
        s.result = result;
        return s;
    }

    FakeVeeam() {
        clusters.addObject().put("id", "c1").put("name", "P3-Cluster03");
        ArrayNode ns = M.createArrayNode();
        ns.addObject().put("id", "n-03").put("name", "p3-hv03");
        ns.addObject().put("id", "n-05").put("name", "p3-hv05");
        nodes.put("c1", ns);
        irStorage.addObject().put("id", "veeam-restore").put("freeSpace", 1000 * GIB);
        metadata.put("id", "rp-3").put("name", "dg-claude01").put("clusterId", "c1").put("subClusterId", "n-05").put("subClusterName", "p3-hv05");
        ArrayNode disks = metadata.putArray("disks");
        disks.addObject().put("id", "p0.hdd_vm-101-disk-0").put("busType", "Scsi").put("index", 0).put("isCdrom", false).put("size", 100 * GIB).put("storageContainerId", "p0.hdd");
        disks.addObject().put("id", "cd").put("busType", "Ide").put("index", 2).put("isCdrom", true).put("size", 0).put("storageContainerId", "p0.hdd");
        metadata.putArray("networkAdapters").addObject().put("macAddress", "AA:BB:CC:DD:EE:FF").put("networkName", "vmbr1");
    }

    static VbrRestClient.RestorePoint point(String id, String time) {
        VbrRestClient.RestorePoint p = new VbrRestClient.RestorePoint();
        p.id = id;
        p.creationTime = time;
        p.type = "Increment";
        p.allowedOperations.add("StartFlrRestore");
        return p;
    }

    @Override
    public List<VbrRestClient.RestorePoint> restorePoints(String backupObjectId) {
        calls.add("restorePoints " + backupObjectId);
        return new ArrayList<>(points);
    }

    @Override
    public JsonNode backupObject(String backupObjectId) {
        calls.add("backupObject " + backupObjectId);
        return object;
    }

    @Override
    public List<JsonNode> backupObjects() {
        return backupObjects;
    }

    @Override
    public String backupName(String backupId) {
        return backupNames.get(backupId);
    }

    @Override
    public JsonNode restorePointMetadata(String restorePointId) {
        calls.add("metadata " + restorePointId);
        return metadata;
    }

    @Override
    public JsonNode clusters() {
        if (clustersFailure != null) {
            throw clustersFailure;
        }
        return clusters;
    }

    @Override
    public JsonNode nodes(String clusterId) {
        return nodes.get(clusterId);
    }

    @Override
    public JsonNode instantRecoveryStorage(String nodeId) {
        calls.add("irStorage " + nodeId);
        return irStorage;
    }

    @Override
    public String inventoryVmId(String smbiosUuid) {
        calls.add("inventory " + smbiosUuid);
        return inventoryId;
    }

    @Override
    public String startInstantRecovery(ObjectNode body) {
        calls.add("startIr");
        lastIrBody = body.deepCopy();
        if (startFailure != null) {
            throw startFailure;
        }
        if (onStart != null) {
            onStart.accept(body);
        }
        return "ir-sess-" + (++irCount);
    }

    @Override
    public VbrRestClient.Session instantRecoverySession(String sessionId) {
        calls.add("irSession " + sessionId);
        if (irGone) {
            throw new CloudRuntimeException("Veeam REST API GET /instantRecovery/sessions failed with HTTP 404");
        }
        return stopped.contains(sessionId) ? session("Stopped", "Success") : ir;
    }

    @Override
    public void stopInstantRecoverySession(String sessionId) {
        calls.add("stopIr " + sessionId);
        stopped.add(sessionId);
        if (onStop != null) {
            onStop.run();
        }
    }

    @Override
    public String startRestore(ObjectNode body) {
        calls.add("startRestore");
        lastRestoreBody = body.deepCopy();
        if (startFailure != null) {
            throw startFailure;
        }
        if (onStart != null) {
            onStart.accept(body);
        }
        return "rs-sess-" + (++restoreCount);
    }

    @Override
    public VbrRestClient.Session restoreSession(String sessionId) {
        calls.add("restoreSession " + sessionId);
        return stopped.contains(sessionId) ? session("Finished", "Failed") : restore;
    }

    @Override
    public void stopSession(String sessionId) {
        calls.add("stopSession " + sessionId);
        stopped.add(sessionId);
    }

    @Override
    public List<PluginSession> sessions(int limit) {
        return sessions;
    }

    @Override
    public JsonNode jobs() {
        return jobs;
    }

    @Override
    public List<String> repositoryIds() {
        return repositories;
    }

    @Override
    public void rescanRepositories(List<String> repositoryIds) {
        calls.add("rescan " + repositoryIds);
    }

    @Override
    public void unpublish(String mountId) {
        calls.add("unpublish " + mountId);
        published.remove(mountId);
    }

    @Override
    public boolean publishExists(String mountId) {
        return published.contains(mountId);
    }
}
