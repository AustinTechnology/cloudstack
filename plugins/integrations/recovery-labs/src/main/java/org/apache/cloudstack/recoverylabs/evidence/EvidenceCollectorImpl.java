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
package org.apache.cloudstack.recoverylabs.evidence;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.spi.EvidenceCollector;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Console screenshot and file proof for a restored lab VM (DESIGN 7.2, 7.3). The management server asks Proxmox for a {@code vncproxy} ticket with the
 * lab token and hands it to the worker on stdin; the worker does the RFB grab. File proof goes offline first (the worker mounts a read-only clone of
 * the VM's disk), then through the guest agent, then through a {@link FlrReader} when one is registered. Every artefact says which path produced it in
 * {@code meta["method"]} and {@code meta["source"]}; a file nothing could read comes back with {@code meta["unavailable"]}, never as a pass.
 *
 * <p>Which target and run a VM belongs to travels in {@link LabVmRef#attrs} under the keys in {@link Attrs}. The target is found by {@code target.id},
 * else by the name in {@code target} (what the restore lane sets), else it is the only target there is. {@code run.id} or {@code run.uuid} let the
 * collector write the cleanup intent rows to the write-ahead log; without either, the worker's own journal is the only record.
 */
public class EvidenceCollectorImpl implements EvidenceCollector {
    private static final Logger LOG = LogManager.getLogger(EvidenceCollectorImpl.class);
    public static final String FLR_LABEL = "from restore point, not from restored VM";
    static final long SCREENSHOT_MILLIS = 90_000;
    static final long EXTRACT_MILLIS = 600_000;
    static final long MAX_CONTENT = 16L * 1024 * 1024;
    static final int HEAD_BYTES = 4096;

    /** Keys of {@link LabVmRef#attrs} this lane reads. The restore lane's {@code vm(handle)} fills them. */
    public static final class Attrs {
        /** The target's numeric id. The restore lane sets only {@link #TARGET_NAME}, which is accepted too. */
        public static final String TARGET_ID = "target.id";
        public static final String TARGET_NAME = "target";
        public static final String RUN_ID = "run.id";
        /** The run's uuid; the run id is looked up from it when {@link #RUN_ID} is absent. */
        public static final String RUN_UUID = "run.uuid";

        private Attrs() {
        }
    }

    @Autowired(required = false)
    private List<TargetCatalog> catalogs = new ArrayList<>();
    @Autowired(required = false)
    private List<FlrReader> flrReaders = new ArrayList<>();
    @Inject
    private WorkerRegistry workers;
    @Inject
    private PveFactory pveFactory;
    @Inject
    private ResourceLog resourceLog;
    @Autowired(required = false)
    private RlStore runs;

    public EvidenceCollectorImpl() {
    }

    public EvidenceCollectorImpl(List<TargetCatalog> catalogs, List<FlrReader> flr, WorkerRegistry workers, PveFactory pveFactory, ResourceLog log, RlStore runs) {
        this.runs = runs;
        this.catalogs = catalogs;
        this.flrReaders = flr;
        this.workers = workers;
        this.pveFactory = pveFactory;
        this.resourceLog = log;
    }

    // ---------------------------------------------------------------- resolution

    TargetRef targetOf(LabVmRef vm) {
        List<TargetRef> all = new ArrayList<>();
        for (TargetCatalog c : catalogs) {
            all.addAll(c.list());
        }
        String id = vm.attrs.get(Attrs.TARGET_ID);
        if (StringUtils.isNotBlank(id)) {
            for (TargetCatalog c : catalogs) {
                TargetRef t = c.find(Long.parseLong(id.trim()));
                if (t != null) {
                    return t;
                }
            }
            throw new CloudRuntimeException("The lab VM names target " + id + ", which is not known");
        }
        String name = vm.attrs.get(Attrs.TARGET_NAME);
        if (StringUtils.isNotBlank(name)) {
            for (TargetRef t : all) {
                if (name.equals(t.name)) {
                    return t;
                }
            }
        }
        if (all.size() == 1) {
            return all.get(0);
        }
        throw new CloudRuntimeException("Cannot tell which target holds VM " + vm.name + ": the restore lane set neither " + Attrs.TARGET_ID + " nor a known "
                + Attrs.TARGET_NAME);
    }

    WorkerRow workerFor(TargetRef target) {
        String ref = target.config.get(TargetConfig.WORKER_ID);
        if (StringUtils.isNotBlank(ref)) {
            WorkerRow w = workers.find(ref);
            if (w == null) {
                throw new CloudRuntimeException("Target " + target.name + " names worker " + ref + ", which does not exist");
            }
            return w;
        }
        List<WorkerRow> usable = new ArrayList<>();
        for (WorkerRow w : workers.list()) {
            if ("Ready".equals(w.state) || "Limited".equals(w.state)) {
                usable.add(w);
            }
        }
        if (usable.size() == 1) {
            return usable.get(0);
        }
        throw new CloudRuntimeException(usable.isEmpty() ? "No lab worker is Ready" : "Target " + target.name + " has no worker set and several are Ready");
    }

    // ---------------------------------------------------------------- screenshot

    @Override
    public Artefact screenshot(LabVmRef vm) {
        TargetRef target = targetOf(vm);
        WorkerRow worker = workerFor(target);
        PveRest pve = pveFactory.open(target.config);
        String path = "/nodes/" + vm.node + "/qemu/" + vm.vmid + "/vncproxy";
        Map<String, String> form = new HashMap<>();
        form.put("websocket", "1");
        form.put("generate-password", "1");
        JsonNode proxy;
        try {
            proxy = pve.post(path, form);
        } catch (RuntimeException e) {
            // an older Proxmox does not know generate-password: the API ticket is then the VNC password (its first 8 characters count)
            form.remove("generate-password");
            proxy = pve.post(path, form);
        }
        Map<String, Object> pveReq = new LinkedHashMap<>();
        java.net.URI api = java.net.URI.create(target.config.get(TargetConfig.PVE_API));
        pveReq.put("host", api.getHost());
        pveReq.put("api_port", api.getPort() < 0 ? 8006 : api.getPort());
        pveReq.put("node", vm.node);
        pveReq.put("vmid", vm.vmid);
        pveReq.put("vnc_port", proxy.path("port").asInt());
        pveReq.put("ticket", proxy.path("ticket").asText());
        if (proxy.hasNonNull("password")) {
            // generate-password=1: the ticket only opens the websocket; QEMU's VNC server asks for this generated password (L1, PVE 9.1)
            pveReq.put("password", proxy.path("password").asText());
        }
        pveReq.put("authorization", "PVEAPIToken=" + target.config.get(TargetConfig.PVE_TOKEN_ID) + "=" + target.config.get(TargetConfig.PVE_TOKEN_SECRET));
        pveReq.put("validate_tls", !"false".equalsIgnoreCase(target.config.get(TargetConfig.PVE_VALIDATE_SSL)));
        Map<String, Object> req = WorkerRegistry.request("screenshot");
        req.put("pve", pveReq);
        req.put("timeout", 45);
        Map<String, Object> res = workers.call(worker, req, SCREENSHOT_MILLIS);
        byte[] png = Base64.getDecoder().decode(String.valueOf(res.get("png_b64")));
        String claimed = String.valueOf(res.get("sha256"));
        if (!Artefact.sha256Of(png).equalsIgnoreCase(claimed)) {
            throw new CloudRuntimeException("The screenshot changed on its way from the worker (hash mismatch)");
        }
        Artefact a = new Artefact();
        a.name = "screenshot.png";
        a.contentType = "image/png";
        a.data = png;
        a.sha256 = claimed.toLowerCase();
        a.captured = Instant.now();
        a.meta.put("kind", "screenshot");
        a.meta.put("method", "rfb");
        a.meta.put("width", String.valueOf(res.get("width")));
        a.meta.put("height", String.valueOf(res.get("height")));
        a.meta.put("blank", String.valueOf(res.get("blank")));
        a.meta.put("worker", worker.name);
        a.meta.put("worker_pyz_sha256", String.valueOf(res.get("pyz_sha256")));
        a.meta.put("node", vm.node);
        a.meta.put("vmid", vm.vmid);
        return a;
    }

    // ---------------------------------------------------------------- file proof

    @Override
    public List<Artefact> extract(LabVmRef vm, List<FileSpec> files) {
        TargetRef target = targetOf(vm);
        List<Artefact> out = new ArrayList<>();
        Map<Integer, Map<String, Object>> offline = new HashMap<>();
        String offlineWhy = null;
        try {
            offline = offline(vm, target, files);
        } catch (RuntimeException e) {
            offlineWhy = e.getMessage();
            LOG.warn("Offline extraction for VM {} did not run: {}", vm.name, e.getMessage());
        }
        PveRest pve = null;
        for (int i = 0; i < files.size(); i++) {
            FileSpec f = files.get(i);
            List<String> why = new ArrayList<>();
            Map<String, Object> o = offline.get(i);
            Artefact a = null;
            if (o != null && Boolean.TRUE.equals(o.get("ok"))) {
                a = fromWorker(f, i, o);
            } else {
                why.add("offline: " + (o != null ? StringUtils.defaultIfBlank(str(o.get("unavailable")), str(o.get("error"))) : StringUtils.defaultIfBlank(offlineWhy, "no result")));
                if (pve == null) {
                    try {
                        pve = pveFactory.open(target.config);
                    } catch (RuntimeException e) {
                        why.add("guest agent: " + e.getMessage());
                    }
                }
                if (pve != null) {
                    try {
                        a = viaGuestAgent(pve, vm, f, i);
                    } catch (RuntimeException e) {
                        why.add("guest agent: " + StringUtils.abbreviate(e.getMessage(), 200));
                    }
                }
                if (a == null) {
                    a = viaFlr(vm, f, i, why);
                }
                if (a != null && !why.isEmpty()) {
                    a.meta.put("fallback_from", String.join("; ", why));
                }
            }
            out.add(a != null ? a : unavailable(f, i, why));
        }
        return out;
    }

    /** One worker call for all files: the clone, the nbd device and the mounts are made once and torn down once. */
    private Map<Integer, Map<String, Object>> offline(LabVmRef vm, TargetRef target, List<FileSpec> files) {
        if (vm.disks.isEmpty()) {
            throw new CloudRuntimeException("the restore lane gave no disks for the VM");
        }
        WorkerRow worker = workerFor(target);
        if (!WorkerRegistry.missingTools(capabilitiesOf(worker)).isEmpty()) {
            throw new CloudRuntimeException("worker " + worker.name + " lacks " + WorkerRegistry.missingTools(capabilitiesOf(worker)));
        }
        PveRest pve = pveFactory.open(target.config);
        List<String> disks = DiskResolver.resolve(pve, vm);
        String runId = runIdOf(vm);
        String id = mountId(vm, runId);
        Map<String, Object> req = WorkerRegistry.request("extract");
        req.put("id", id);
        req.put("disks", disks);
        List<Map<String, Object>> specs = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("index", i);
            s.put("path", files.get(i).path);
            s.put("volume_hint", files.get(i).volumeHint);
            s.put("keep_content", files.get(i).keepContent);
            specs.add(s);
        }
        req.put("files", specs);
        req.put("max_content", MAX_CONTENT);
        long[] rows = intend(vm, runId, worker, id, disks);
        // an SSH failure here may have created something before it failed: the rows stay intended and the reaper checks them
        Map<String, Object> res = workers.call(worker, req, EXTRACT_MILLIS);
        settle(rows, res);
        Map<Integer, Map<String, Object>> byIndex = new HashMap<>();
        Object list = res.get("files");
        if (list instanceof List) {
            for (Object x : (List<?>) list) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) x;
                byIndex.put(((Number) m.get("index")).intValue(), m);
                m.put("worker", worker.name);
                m.put("worker_pyz_sha256", res.get("pyz_sha256"));
                m.putIfAbsent("method", res.get("method"));
            }
        }
        return byIndex;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capabilitiesOf(WorkerRow w) {
        try {
            return StringUtils.isBlank(w.capabilities) ? new HashMap<>() : new com.fasterxml.jackson.databind.ObjectMapper().readValue(w.capabilities, Map.class);
        } catch (java.io.IOException e) {
            return new HashMap<>();
        }
    }

    /** The run's numeric id from the attrs, looked up from the run uuid when only that is given, or null. */
    private String runIdOf(LabVmRef vm) {
        String runId = vm.attrs.get(Attrs.RUN_ID);
        String runUuid = vm.attrs.get(Attrs.RUN_UUID);
        if (StringUtils.isBlank(runId) && StringUtils.isNotBlank(runUuid) && runs != null) {
            Run r = runs.findRunByUuid(runUuid);
            runId = r == null ? null : String.valueOf(r.id);
        }
        return StringUtils.trimToNull(runId);
    }

    static String mountId(LabVmRef vm, String runId) {
        String run = StringUtils.defaultIfBlank(runId, StringUtils.defaultString(vm.vmid));
        return "rl-" + EvidenceStoreImpl.safe(run) + "-" + EvidenceStoreImpl.safe(StringUtils.abbreviate(StringUtils.defaultString(vm.name), 24)) + "-ev";
    }

    /** Write-ahead rows for what the offline path may create. Without a run id in the attrs there is no run to attach them to, and the worker's own journal covers it. */
    private long[] intend(LabVmRef vm, String runId, WorkerRow worker, String id, List<String> disks) {
        if (runId == null || resourceLog == null) {
            return new long[0];
        }
        RunRef run = new RunRef(Long.parseLong(runId), vm.attrs.get(Attrs.RUN_UUID), 0, 0, null, "", false);
        List<Long> rows = new ArrayList<>();
        for (String d : disks) {
            if (d.startsWith("rbd:")) {
                rows.add(resourceLog.intend(run, ResourceKind.RBD_CLONE, worker.id + "|" + id + "|" + d.substring(4).split("/")[0]));
                break;
            }
        }
        rows.add(resourceLog.intend(run, ResourceKind.WORKER_MOUNT, worker.id + "|" + id));
        long[] out = new long[rows.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = rows.get(i);
        }
        return out;
    }

    /** The worker ran and said what it left behind: a row is {@code created} then {@code deleted} only when nothing remains. */
    private void settle(long[] rows, Map<String, Object> res) {
        boolean clean = !(res.get("remaining") instanceof List) || ((List<?>) res.get("remaining")).isEmpty();
        for (long r : rows) {
            resourceLog.created(r);
            if (clean) {
                resourceLog.deleted(r);
            }
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private Artefact fromWorker(FileSpec f, int index, Map<String, Object> o) {
        Artefact a = base(f, index);
        byte[] head = Base64.getDecoder().decode(str(o.get("head_b64")) == null ? "" : str(o.get("head_b64")));
        byte[] content = o.get("content_b64") == null ? null : Base64.getDecoder().decode(str(o.get("content_b64")));
        a.data = content != null ? content : head;
        a.sha256 = Artefact.sha256Of(a.data);
        a.meta.put("size", str(o.get("size")));
        a.meta.put("sha256", str(o.get("sha256")));
        a.meta.put("mtime", str(o.get("mtime")));
        a.meta.put("method", str(o.get("method")));
        a.meta.put("source", "read from the restored VM's disk through a read-only clone");
        a.meta.put("worker", str(o.get("worker")));
        a.meta.put("worker_pyz_sha256", str(o.get("worker_pyz_sha256")));
        a.meta.put("content", content != null ? "full" : "first " + HEAD_BYTES + " bytes");
        return a;
    }

    private Artefact viaGuestAgent(PveRest pve, LabVmRef vm, FileSpec f, int index) {
        Map<String, String> q = new HashMap<>();
        q.put("file", f.path);
        JsonNode r = pve.get("/nodes/" + vm.node + "/qemu/" + vm.vmid + "/agent/file-read", q);
        if (!r.has("content")) {
            throw new CloudRuntimeException("the agent returned no content");
        }
        byte[] all = r.path("content").asText().getBytes(StandardCharsets.UTF_8);
        boolean truncated = r.path("truncated").asBoolean(false);
        Artefact a = base(f, index);
        a.data = f.keepContent ? all : java.util.Arrays.copyOf(all, Math.min(all.length, HEAD_BYTES));
        a.sha256 = Artefact.sha256Of(a.data);
        a.meta.put("size", String.valueOf(all.length));
        a.meta.put("sha256", Artefact.sha256Of(all));
        a.meta.put("method", "qga");
        a.meta.put("source", "read from the running guest through the guest agent");
        a.meta.put("truncated", String.valueOf(truncated));
        a.meta.put("caveat", "Proxmox returns the content as a JSON string, so size and hash are exact only for text files, and the agent is capped at 16 MiB");
        a.meta.put("content", f.keepContent ? "full" : "first " + HEAD_BYTES + " bytes");
        return a;
    }

    private Artefact viaFlr(LabVmRef vm, FileSpec f, int index, List<String> why) {
        if (flrReaders == null || flrReaders.isEmpty()) {
            why.add("Veeam FLR: not available in this build");
            return null;
        }
        for (FlrReader r : flrReaders) {
            try {
                Artefact a = r.read(vm, f);
                if (a != null) {
                    a.name = StringUtils.defaultIfBlank(a.name, base(f, index).name);
                    a.meta.put("method", "flr");
                    a.meta.put("source", FLR_LABEL);
                    a.sha256 = Artefact.sha256Of(a.data);
                    return a;
                }
            } catch (RuntimeException e) {
                why.add("Veeam FLR: " + StringUtils.abbreviate(e.getMessage(), 200));
            }
        }
        why.add("Veeam FLR: the restore point could not be browsed for this file");
        return null;
    }

    private Artefact unavailable(FileSpec f, int index, List<String> why) {
        Artefact a = base(f, index);
        a.meta.put("unavailable", StringUtils.abbreviate(String.join("; ", why), 900));
        a.sha256 = Artefact.sha256Of(a.data);
        return a;
    }

    private static Artefact base(FileSpec f, int index) {
        Artefact a = new Artefact();
        String leaf = f.path.replaceAll("^.*[\\\\/]", "");
        a.name = String.format("file-%02d-%s", index + 1, EvidenceStoreImpl.safe(StringUtils.defaultIfBlank(leaf, "file")));
        a.captured = Instant.now();
        a.meta.put("kind", "file");
        a.meta.put("path", f.path);
        return a;
    }
}
