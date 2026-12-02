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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.junit.Before;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The collector against a scripted worker and a scripted Proxmox: no SSH, no VNC, no secrets of any real system. */
public class EvidenceCollectorTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TICKET = "PVEVNC:fake-ticket-123";
    private static final String VNC_PASSWORD = "Gen3rated";
    private static final String TOKEN_SECRET = "fake-token-secret-000";

    private MemEvidenceRepo repo;
    private FakeWorkerTransport transport;
    private WorkerRegistry registry;
    private final List<String> pveCalls = new ArrayList<>();
    private final Map<String, String> agentFiles = new HashMap<>();
    private final List<String> log = new ArrayList<>();
    private boolean failGeneratePassword;
    private EvidenceCollectorImpl collector;
    private TargetRef target;
    private WorkerRow worker;
    private List<FlrReader> flr = new ArrayList<>();
    private org.apache.cloudstack.recoverylabs.MemRlStore rlStore;

    private class FakePve extends PveRest {
        FakePve() throws Exception {
            super("https://pve.invalid:8006", "rl@pve!lab", TOKEN_SECRET, true, 5);
        }

        @Override
        public JsonNode post(String path, Map<String, String> form) {
            pveCalls.add("POST " + path + " " + new java.util.TreeMap<>(form));
            if (failGeneratePassword && form.containsKey("generate-password")) {
                throw new CloudRuntimeException("Proxmox API POST failed with HTTP 400");
            }
            com.fasterxml.jackson.databind.node.ObjectNode r = JSON.createObjectNode().put("port", 5901).put("ticket", TICKET).put("user", "rl@pve!lab");
            if (form.containsKey("generate-password")) {
                r.put("password", VNC_PASSWORD);
            }
            return r;
        }

        @Override
        public JsonNode get(String path, Map<String, String> query) {
            pveCalls.add("GET " + path + (query == null ? "" : " " + query));
            if (path.endsWith("/agent/file-read")) {
                String f = query.get("file");
                if (!agentFiles.containsKey(f)) {
                    throw new CloudRuntimeException("Proxmox API GET " + path + " failed with HTTP 500 QEMU guest agent is not running");
                }
                return JSON.createObjectNode().put("content", agentFiles.get(f)).put("truncated", false);
            }
            if (path.contains("/content/")) {
                return JSON.createObjectNode().put("path", "/mnt/pve/veeam-restore/images/990001/vm-990001-disk-0.qcow2").put("format", "qcow2");
            }
            throw new CloudRuntimeException("unexpected " + path);
        }
    }

    private static LabVmRef vm(String... disks) {
        LabVmRef v = new LabVmRef();
        v.node = "p3-hv03";
        v.vmid = "990001";
        v.name = "web01";
        v.disks.addAll(Arrays.asList(disks));
        return v;
    }

    private static FileSpec file(String path, boolean keep) {
        FileSpec f = new FileSpec();
        f.path = path;
        f.keepContent = keep;
        return f;
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] png() {
        return new byte[] {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
    }

    @Before
    public void setUp() throws Exception {
        repo = new MemEvidenceRepo();
        transport = new FakeWorkerTransport();
        registry = new WorkerRegistry(repo, transport, (t, u, e, d, x) -> { });
        transport.handlers.put("capabilities", r -> new HashMap<>(FakeWorkerTransport.tools(true)));
        worker = registry.add("rl-worker-p3", "10.0.0.5", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        registry.test(worker.uuid, false, 1L);
        target = new TargetRef();
        target.id = 7;
        target.name = "p3-lab";
        target.config.put(TargetConfig.PVE_API, "https://pve.invalid:8006");
        target.config.put(TargetConfig.PVE_TOKEN_ID, "rl@pve!lab");
        target.config.put(TargetConfig.PVE_TOKEN_SECRET, TOKEN_SECRET);
        target.config.put(TargetConfig.WORKER_ID, worker.uuid);
        TargetCatalog catalog = new TargetCatalog() {
            @Override
            public TargetRef find(long id) {
                return id == 7 ? target : null;
            }

            @Override
            public List<TargetRef> list() {
                return Collections.singletonList(target);
            }

            @Override
            public TargetCapacity capacity(TargetRef t) {
                return null;
            }
        };
        ResourceLog rl = new ResourceLog() {
            private long n = 0;

            @Override
            public long intend(RunRef run, ResourceKind kind, String extRef) {
                log.add("intend " + run.id + " " + kind.db() + " " + extRef);
                return ++n;
            }

            @Override
            public void created(long id) {
                log.add("created " + id);
            }

            @Override
            public void deleted(long id) {
                log.add("deleted " + id);
            }

            @Override
            public void failed(long id, String why) {
                log.add("failed " + id);
            }
        };
        PveFactory pveFactory = new PveFactory() {
            @Override
            public PveRest open(Map<String, String> config) {
                try {
                    return new FakePve();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        rlStore = new org.apache.cloudstack.recoverylabs.MemRlStore();
        collector = new EvidenceCollectorImpl(Collections.singletonList(catalog), flr, registry, pveFactory, rl, rlStore);
    }

    // ---------------------------------------------------------------- screenshot

    private void scriptScreenshot(boolean tamper) {
        transport.handlers.put("screenshot", r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("png_b64", Base64.getEncoder().encodeToString(png()));
            m.put("sha256", tamper ? "00".repeat(32) : Artefact.sha256Of(png()));
            m.put("width", 1024);
            m.put("height", 768);
            m.put("blank", false);
            return m;
        });
    }

    @Test
    public void screenshotAsksProxmoxForATicketAndHandsItToTheWorkerOnly() {
        scriptScreenshot(false);
        Artefact a = collector.screenshot(vm("rbd:p/img"));
        assertEquals("image/png", a.contentType);
        assertEquals("screenshot.png", a.name);
        assertEquals(Artefact.sha256Of(png()), a.sha256);
        assertEquals("1024", a.meta.get("width"));
        assertTrue(pveCalls.get(0), pveCalls.get(0).startsWith("POST /nodes/p3-hv03/qemu/990001/vncproxy"));
        assertTrue(pveCalls.get(0), pveCalls.get(0).contains("websocket=1"));
        @SuppressWarnings("unchecked")
        Map<String, Object> pve = (Map<String, Object>) transport.requests.get(transport.requests.size() - 1).get("pve");
        assertEquals(TICKET, pve.get("ticket"));
        assertEquals(VNC_PASSWORD, pve.get("password"));
        assertEquals(5901, pve.get("vnc_port"));
        assertEquals("pve.invalid", pve.get("host"));
        assertEquals("PVEAPIToken=rl@pve!lab=" + TOKEN_SECRET, pve.get("authorization"));
        // neither the ticket nor the token reaches the stored artefact
        String stored = a.meta.toString() + a.name;
        assertFalse(stored.contains(TICKET));
        assertFalse(stored.contains(TOKEN_SECRET));
        assertFalse(stored.contains(VNC_PASSWORD));
    }

    @Test
    public void anOlderProxmoxWithoutGeneratePasswordIsRetriedWithoutIt() {
        scriptScreenshot(false);
        failGeneratePassword = true;
        collector.screenshot(vm("rbd:p/img"));
        assertEquals(2, pveCalls.size());
        assertTrue(pveCalls.get(0).contains("generate-password=1"));
        assertFalse(pveCalls.get(1).contains("generate-password"));
        @SuppressWarnings("unchecked")
        Map<String, Object> pve = (Map<String, Object>) transport.requests.get(transport.requests.size() - 1).get("pve");
        assertFalse(pve.containsKey("password"));
    }

    @Test
    public void aScreenshotThatChangedOnTheWayFromTheWorkerIsRefused() {
        scriptScreenshot(true);
        try {
            collector.screenshot(vm("rbd:p/img"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage().contains("hash mismatch"));
        }
    }

    @Test
    public void noWorkerNoTargetAreClearErrors() {
        worker.state = "Failed";
        repo.saveWorker(worker);
        try {
            collector.screenshot(vm("rbd:p/img"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Failed"));
        }
    }

    // ---------------------------------------------------------------- file proof

    private void scriptExtract(Map<String, Object>... files) {
        transport.handlers.put("extract", r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("method", "offline-rbd");
            m.put("files", Arrays.asList(files));
            m.put("remaining", new ArrayList<>());
            return m;
        });
    }

    private static Map<String, Object> ok(int index, String content) {
        Map<String, Object> f = new HashMap<>();
        f.put("index", index);
        f.put("ok", true);
        f.put("size", content.length());
        f.put("sha256", Artefact.sha256Of(content.getBytes(StandardCharsets.UTF_8)));
        f.put("mtime", "2026-12-01T00:00:00Z");
        f.put("head_b64", b64(content));
        return f;
    }

    private static Map<String, Object> no(int index, String key, String why) {
        Map<String, Object> f = new HashMap<>();
        f.put("index", index);
        f.put("ok", false);
        f.put(key, why);
        return f;
    }

    @SuppressWarnings("unchecked")
    @Test
    public void offlineIsTriedFirstAndSaysWhichPathWasUsed() {
        scriptExtract(ok(0, "127.0.0.1 localhost"));
        List<Artefact> out = collector.extract(vm("rbd:p/img"), Collections.singletonList(file("C:\\Windows\\System32\\drivers\\etc\\hosts", false)));
        Artefact a = out.get(0);
        assertFalse(a.unavailable());
        assertEquals("offline-rbd", a.meta.get("method"));
        assertTrue(a.meta.get("source").contains("read-only clone"));
        assertEquals("19", a.meta.get("size"));
        assertEquals("file-01-hosts", a.name);
        assertEquals("the artefact hash is the stored bytes, the file hash is in meta", Artefact.sha256Of(a.data), a.sha256);
        assertTrue("agent not asked when offline worked", pveCalls.stream().noneMatch(c -> c.contains("file-read")));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void whenOfflineCannotReadAFileTheGuestAgentIsTheSecondChoiceAndTheFallbackIsRecorded() {
        Map<String, Object> full = ok(1, "kept in full");
        full.put("content_b64", b64("kept in full"));
        scriptExtract(no(0, "unavailable", "volume is BitLocker encrypted"), full);
        agentFiles.put("C:\\data\\a.txt", "from the guest");
        List<Artefact> out = collector.extract(vm("rbd:p/img"), Arrays.asList(file("C:\\data\\a.txt", false), file("/etc/b.conf", true)));
        Artefact a = out.get(0);
        assertEquals("qga", a.meta.get("method"));
        assertTrue(a.meta.get("fallback_from"), a.meta.get("fallback_from").contains("BitLocker"));
        assertEquals("from the guest", new String(a.data, StandardCharsets.UTF_8));
        assertEquals("14", a.meta.get("size"));
        assertEquals("offline-rbd", out.get(1).meta.get("method"));
        assertEquals("full content when the job asks for it", "full", out.get(1).meta.get("content"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aFileNothingCanReadComesBackUnavailableWithEveryReasonNeverAsAPass() {
        scriptExtract(no(0, "error", "no such file in any mounted filesystem"));
        List<Artefact> out = collector.extract(vm("rbd:p/img"), Collections.singletonList(file("C:\\nope.txt", false)));
        Artefact a = out.get(0);
        assertTrue(a.unavailable());
        String why = a.meta.get("unavailable");
        assertTrue(why, why.contains("offline: no such file"));
        assertTrue(why, why.contains("guest agent: "));
        assertTrue(why, why.contains("Veeam FLR: not available in this build"));
        assertEquals("nothing is stored for it", 0, a.data.length);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void flrIsLastAndLabelledFromRestorePoint() {
        scriptExtract(no(0, "error", "unreadable"));
        flr.add((v, f) -> {
            Artefact x = new Artefact();
            x.data = "from the backup".getBytes(StandardCharsets.UTF_8);
            x.meta.put("size", "15");
            return x;
        });
        Artefact a = collector.extract(vm("rbd:p/img"), Collections.singletonList(file("/etc/os-release", false))).get(0);
        assertEquals("flr", a.meta.get("method"));
        assertEquals("from restore point, not from restored VM", a.meta.get("source"));
        assertFalse(a.unavailable());
        assertTrue(a.meta.get("fallback_from").contains("guest agent"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aWorkerWithoutQemuNbdSkipsOfflineAndUsesTheAgent() {
        transport.handlers.put("capabilities", r -> new HashMap<>(FakeWorkerTransport.tools(false)));
        registry.test(worker.uuid, false, 1L);
        agentFiles.put("/etc/hostname", "web01");
        Artefact a = collector.extract(vm("rbd:p/img"), Collections.singletonList(file("/etc/hostname", false))).get(0);
        assertEquals("qga", a.meta.get("method"));
        assertTrue(a.meta.get("fallback_from"), a.meta.get("fallback_from").contains("offline: worker rl-worker-p3 lacks"));
        assertTrue("the worker was never asked to extract", transport.requests.stream().noneMatch(r -> "extract".equals(r.get("op"))));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aProxmoxVolumeIdIsResolvedToItsPathBeforeTheWorkerSeesIt() {
        scriptExtract(ok(0, "x"));
        collector.extract(vm("veeam-restore:990001/vm-990001-disk-0.qcow2"), Collections.singletonList(file("/x", false)));
        Map<String, Object> req = transport.requests.stream().filter(r -> "extract".equals(r.get("op"))).findFirst().get();
        assertEquals(Collections.singletonList("file:/mnt/pve/veeam-restore/images/990001/vm-990001-disk-0.qcow2"), req.get("disks"));
        assertEquals("rl-990001-web01-ev", req.get("id"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void theWriteAheadLogGetsAnIntentForTheCloneAndTheMountAndSettlesThemWhenNothingRemains() {
        scriptExtract(ok(0, "x"));
        LabVmRef v = vm("rbd:rbd-lab/vm-990001-disk-0");
        v.attrs.put(EvidenceCollectorImpl.Attrs.RUN_ID, "42");
        v.attrs.put(EvidenceCollectorImpl.Attrs.RUN_UUID, "run-uuid");
        collector.extract(v, Collections.singletonList(file("/x", false)));
        assertEquals(Arrays.asList("intend 42 rbd_clone " + worker.id + "|rl-42-web01-ev|rbd-lab", "intend 42 worker_mount " + worker.id + "|rl-42-web01-ev",
                "created 1", "deleted 1", "created 2", "deleted 2"), log);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void rowsStayCreatedWhenTheWorkerReportsLeftovers() {
        transport.handlers.put("extract", r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("files", Collections.singletonList(ok(0, "x")));
            m.put("remaining", Collections.singletonList("worker_mount:/run/rl-worker/mnt/x"));
            return m;
        });
        LabVmRef v = vm("rbd:rbd-lab/vm-990001-disk-0");
        v.attrs.put(EvidenceCollectorImpl.Attrs.RUN_ID, "42");
        collector.extract(v, Collections.singletonList(file("/x", false)));
        assertTrue(log.toString(), log.contains("created 1") && log.contains("created 2"));
        assertTrue("a row is only deleted when the cleanup was read back", log.stream().noneMatch(l -> l.startsWith("deleted")));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void anSshFailureLeavesTheIntentRowsForTheReaperAndFallsBackToTheAgent() {
        transport.handlers.put("extract", r -> {
            throw new CloudRuntimeException("boom");
        });
        agentFiles.put("/x", "agent bytes");
        LabVmRef v = vm("rbd:rbd-lab/vm-990001-disk-0");
        v.attrs.put(EvidenceCollectorImpl.Attrs.RUN_ID, "42");
        Artefact a = collector.extract(v, Collections.singletonList(file("/x", false))).get(0);
        assertEquals("qga", a.meta.get("method"));
        assertEquals(2, log.size());
        assertTrue(log.stream().allMatch(l -> l.startsWith("intend")));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void theRestoreLanesTargetNameAndARunUuidAreEnoughToFindTheTargetAndTheRun() {
        scriptExtract(ok(0, "x"));
        org.apache.cloudstack.recoverylabs.core.RlModel.Run run = new org.apache.cloudstack.recoverylabs.core.RlModel.Run();
        rlStore.insertRun(run);
        LabVmRef v = vm("rbd:rbd-lab/vm-990001-disk-0");
        v.attrs.put(EvidenceCollectorImpl.Attrs.TARGET_NAME, "p3-lab");
        v.attrs.put(EvidenceCollectorImpl.Attrs.RUN_UUID, run.uuid);
        collector.extract(v, Collections.singletonList(file("/x", false)));
        assertEquals("intend " + run.id + " rbd_clone " + worker.id + "|rl-" + run.id + "-web01-ev|rbd-lab", log.get(0));
    }

    @Test
    public void nothingIsAssumedWhenSeveralTargetsExistAndTheVmNamesNone() {
        TargetCatalog two = new TargetCatalog() {
            @Override
            public TargetRef find(long id) {
                return null;
            }

            @Override
            public List<TargetRef> list() {
                return Arrays.asList(target, target);
            }

            @Override
            public TargetCapacity capacity(TargetRef t) {
                return null;
            }
        };
        EvidenceCollectorImpl c = new EvidenceCollectorImpl(Collections.singletonList(two), flr, registry, new PveFactory(), null, null);
        try {
            c.screenshot(vm("rbd:p/img"));
            fail();
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(EvidenceCollectorImpl.Attrs.TARGET_ID));
        }
    }
}
