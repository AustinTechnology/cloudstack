// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.inject.Inject;

import com.cloud.utils.component.PluggableService;
import org.apache.cloudstack.framework.extensions.credentials.ResolvedCredential;

public class CandidateCatalog implements PluggableService {
    @Inject private NodeCatalog nodes;
    @Override public List<Class<?>> getCommands() { return List.of(ListHyperVMigrationCandidatesCmd.class); }

    static final class Source {
        final String cluster;
        final TrustedSourceBinding.SourceRecord record;
        Source(ResultSet r) throws SQLException {
            cluster = r.getString(7);
            record = new TrustedSourceBinding.SourceRecord(r.getString(1), r.getString(2), List.of(r.getString(3).split(",", -1)),
                    TrustedSourceBinding.Transport.valueOf(r.getString(4)), r.getString(5), r.getString(6), true);
        }
    }
    static Source source(String id) throws SQLException {
        try (Connection c = JobCatalog.db(); PreparedStatement p = c.prepareStatement("SELECT uuid,name,seed_hosts,transport,trust_profile,credential_ref,cluster_uuid FROM hvmig_source WHERE uuid=? AND removed IS NULL AND tls_verify=1")) {
            p.setString(1, NodeCatalog.id(id));
            try (ResultSet r = p.executeQuery()) { if (r.next()) { return new Source(r); } }
        }
        throw new IllegalArgumentException("Saved source not found");
    }

    static final long LIST_MAX_AGE_MS = 45_000L, PLAN_MAX_AGE_MS = 600_000L, WAIT_MS = 85_000L;
    private static final org.apache.logging.log4j.Logger LOG = org.apache.logging.log4j.LogManager.getLogger(CandidateCatalog.class);
    private static final java.util.concurrent.ExecutorService WORKERS = java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "hvmig-inventory"); t.setDaemon(true); return t; });
    private static final Map<String, Run> RUNS = new java.util.HashMap<>();

    /** One inventory computation. A caller waits up to {@link #WAIT_MS} (the public proxy cuts requests at 100 s); a slower run keeps going and the next call reads it. */
    static final class Run {
        final long started = System.currentTimeMillis();
        volatile long finished;
        final java.util.concurrent.CompletableFuture<List<CandidateResponse>> result = new java.util.concurrent.CompletableFuture<>();
    }

    public List<CandidateResponse> inventory(String sourceId, String nodeId, String hostId) { return inventory(sourceId, nodeId, hostId, LIST_MAX_AGE_MS); }

    public List<CandidateResponse> inventory(String sourceId, String nodeId, String hostId, long maxAgeMs) {
        SourceCatalog.requireAdmin();
        Source saved; MigrationNodeTransport.NodeTarget target;
        try { saved = source(sourceId); target = nodes.target(nodeId, hostId); }
        catch (Exception e) { throw new IllegalStateException("Inventory unavailable. Check the saved source, node, engine and vault configuration."); }
        String key = sourceId + "|" + nodeId + "|" + hostId; Run run; boolean start = false;
        synchronized (RUNS) {
            run = RUNS.get(key);
            if (run == null || (run.result.isDone() && (run.result.isCompletedExceptionally() || System.currentTimeMillis() - run.finished > maxAgeMs))) { run = new Run(); RUNS.put(key, run); start = true; }
        }
        if (start) {
            final Run r = run; final Source s = saved; final MigrationNodeTransport.NodeTarget t = target;
            WORKERS.execute(new org.apache.cloudstack.managed.context.ManagedContextRunnable() {
                @Override protected void runInContext() {
                    try { r.result.complete(collect(sourceId, s, t)); }
                    catch (Throwable e) {
                        // Operator diagnostics only: exception type and throw site, never the message (it may carry provider text).
                        StackTraceElement[] frames = e.getStackTrace(); String at = frames.length == 0 ? "" : frames[0] + (frames.length > 1 ? " <- " + frames[1] : "");
                        LOG.warn("Hyper-V migration inventory unavailable: {} at {}", e.getClass().getSimpleName(), at);
                        r.result.completeExceptionally(e);
                    } finally { r.finished = System.currentTimeMillis(); }
                }
            });
        }
        try { return run.result.get(WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException("Inventory is still running (" + (System.currentTimeMillis() - run.started) / 1000 + " s so far). Run it again in a minute to read the result.");
        }
        catch (java.util.concurrent.ExecutionException | InterruptedException e) {
            if (e instanceof InterruptedException) { Thread.currentThread().interrupt(); }
            throw new IllegalStateException("Inventory unavailable. Check the saved source, node, engine and vault configuration.");
        }
    }

    private List<CandidateResponse> collect(String sourceId, Source saved, MigrationNodeTransport.NodeTarget target) throws Exception {
        long t0 = System.currentTimeMillis();
        var args = new TrustedSourceBinding().inventoryArgs(new TrustedSourceBinding.InventorySelection(sourceId), id -> saved.record);
        var transport = new PinnedMigrationTransport();
        try (var resolver = VaultSettings.open()) {
            MigrationCredentialVault vault = new MigrationCredentialVault(resolver);
            Map<?, ?> caps = (Map<?, ?>) transport.request(target, Map.of("version", 1, "op", "capabilities"), vault).get("result");
            if (!target.engineSha256().equals(caps.get("artifact_sha256")) || !((List<?>) caps.get("ops")).contains("inventory")) { throw new IllegalStateException(); }
            List<CandidateResponse> rows = new ArrayList<>();
            try (ResolvedCredential cred = vault.winrm(UUID.fromString(saved.record.uuid()))) {
                cred.useSecret(secret -> {
                    Map<String, Object> request = Map.of("version", 1, "op", "inventory", "args", args,
                            "credentials", Map.of("winrm", Map.of("username", cred.username(), "password", secret)));
                    Map<?, ?> data = (Map<?, ?>) transport.request(target, request, vault).get("result");
                    MigrationCredentialVault.requireNoEcho(data, secret);
                    if (!sourceId.equals(data.get("source_id"))) { throw new IllegalStateException(); }
                    List<?> vms = (List<?>) data.get("vms");
                    boolean partial = !"complete".equals(data.get("status"));
                    if (partial && vms.isEmpty()) { throw new IllegalStateException(); }
                    List<String> lost = lostHosts(data);
                    LOG.info("Hyper-V migration inventory: status={} vms={} nodes={} failures={} engineMs={}", data.get("status"), vms.size(), data.get("nodes"), data.get("failures"), System.currentTimeMillis() - t0);
                    try (Connection c = JobCatalog.db()) {
                        for (Object vm : vms) { rows.add(join(c, saved, (Map<?, ?>) vm, lost)); }
                        addNames(c, rows);
                    } catch (SQLException e) { throw new IllegalStateException(e); }
                });
            }
            for (CandidateResponse r : rows) { LOG.info("Hyper-V migration inventory row: eligible={} managed={} blockers={}", r.eligible, r.inCloudStack, r.blockers); }
            return rows;
        }
    }

    /** Names for the UUIDs the rows carry; the UUIDs stay in the rows. */
    static void addNames(Connection c, List<CandidateResponse> rows) throws SQLException {
        List<String> ids = new ArrayList<>();
        for (CandidateResponse r : rows) {
            ids.add(r.serviceOfferingUuid); ids.add(r.cloudStackVmId);
            for (Map<String, Object> d : r.disks) { ids.add((String) d.get("sourcePoolUuid")); }
            for (Map<String, Object> n : r.nics) { ids.add((String) n.get("networkUuid")); }
        }
        Map<String, String> names = NameResolver.resolve(c, ids);
        for (CandidateResponse r : rows) {
            r.serviceOfferingName = names.get(r.serviceOfferingUuid); r.cloudStackVmName = names.get(r.cloudStackVmId);
            for (Map<String, Object> d : r.disks) { if (names.containsKey(d.get("sourcePoolUuid"))) { d.put("poolName", names.get(d.get("sourcePoolUuid"))); } }
            for (Map<String, Object> n : r.nics) { if (names.containsKey(n.get("networkUuid"))) { n.put("networkName", names.get(n.get("networkUuid"))); } }
        }
    }

    /** Hosts the engine could not inventory (failed or not enrolled): their VMs are not listed, which the operator must be told. */
    private static List<String> lostHosts(Map<?, ?> data) {
        List<String> lost = new ArrayList<>();
        if (data.get("failures") instanceof List) {
            for (Object f : (List<?>) data.get("failures")) {
                if (f instanceof Map && ((Map<?, ?>) f).get("host") instanceof String && !"inventory_truncated".equals(((Map<?, ?>) f).get("code"))) { lost.add(CandidateDetails.label(((Map<?, ?>) f).get("host"))); }
            }
        }
        return lost;
    }

    /** The engine's own per-VM reasons (not evaluated, inspection failed, unsupported configuration) are shown as the engine words them, bounded and cleaned. */
    private static List<String> engineBlockers(Map<?, ?> vm) {
        List<String> out = new ArrayList<>();
        if (vm.get("blockers") instanceof List) {
            for (Object b : (List<?>) vm.get("blockers")) {
                if (b instanceof String && out.size() < 8) { String t = ((String) b).replaceAll("[^\\x20-\\x7E]", " ").trim(); if (!t.isEmpty()) { out.add(t.length() > 300 ? t.substring(0, 300) : t); } }
            }
        }
        return out;
    }

    private CandidateResponse join(Connection c, Source saved, Map<?, ?> vm, List<String> lostHosts) throws SQLException {
        CandidateResponse row = new CandidateResponse(); row.sourceGuid = NodeCatalog.id((String) vm.get("id"));
        String name = (String) vm.get("name"); row.name = name != null && name.matches("[A-Za-z0-9 ._-]{1,128}") ? name : "Unnamed VM";
        row.blockers = new ArrayList<>();
        if (!Boolean.TRUE.equals(vm.get("eligible"))) {
            List<String> why = engineBlockers(vm);
            row.blockers.addAll(why.isEmpty() ? List.of("The source engine did not confirm eligibility.") : why);
        }
        for (String host : lostHosts) { row.warnings.add("Source host " + host + " could not be inventoried; VMs on it are not listed."); }
        matchCloudStack(c, saved.cluster, row, name);
        if (!(vm.get("detail") instanceof Map)) { // not inspected: the engine's own reason is already listed
            if (row.blockers.isEmpty()) { row.blockers.add("The source engine returned no VM detail."); }
            row.eligible = false; return row;
        }
        try { CandidateDetails.join(c, saved.record.uuid(), saved.cluster, row, vm.get("detail")); }
        catch (CandidateDetails.NonL2NetworkException e) { row.blockers.add("A network of this VM in CloudStack is not an L2 network. Only guests on L2 networks can be migrated in this version."); }
        catch (CandidateDetails.Blocked e) { row.blockers.add(e.getMessage()); }
        catch (IllegalArgumentException e) { row.blockers.add("The source engine's VM detail is malformed."); }
        row.eligible = row.blockers.isEmpty();
        return row;
    }

    /**
     * Finds the live CloudStack VM that already stands for this Hyper-V guest, by any identity the failover-cluster
     * extension uses: the GUID or the GUID-derived VMID (adopted guests), a random VMID (guests it deployed; the
     * inventory does not report the notes marker) or the CloudStack instance name, which is the Hyper-V VM name for a
     * deployed guest. Any hit makes the guest Managed; a hit outside the saved source cluster, or a second hit, blocks planning,
     * so a guest with a CloudStack record is never planned as unmanaged (no duplicate record).
     */
    static void matchCloudStack(Connection c, String savedCluster, CandidateResponse row, String rawName) throws SQLException {
        // Do not select mapping details: extension mappings may contain plaintext credentials.
        String sql = "SELECT DISTINCT v.uuid,a.account_name,c.uuid,a.uuid,o.uuid FROM vm_instance v JOIN account a ON a.id=v.account_id "
                + "LEFT JOIN service_offering o ON o.id=v.service_offering_id AND o.removed IS NULL LEFT JOIN vm_instance_details d ON d.vm_id=v.id LEFT JOIN host h ON h.id=COALESCE(v.host_id,v.last_host_id) LEFT JOIN cluster c ON c.id=h.cluster_id "
                + "WHERE v.removed IS NULL AND ((d.name IN ('External:proxmox_vmid','proxmox_vmid','external.proxmox_vmid') AND d.value IN (?,?)) OR v.instance_name=?)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, row.sourceGuid); p.setString(2, extensionVmid(row.sourceGuid)); p.setString(3, rawName == null ? "" : rawName);
            try (ResultSet r = p.executeQuery()) { while (r.next()) {
                if (savedCluster == null || !savedCluster.equals(r.getString(3))) { row.blockers.add("This GUID is registered outside the saved source cluster."); }
                else if (row.inCloudStack) { row.blockers.add("More than one CloudStack VM matches this source GUID."); }
                else { row.cloudStackVmId = r.getString(1); row.owner = r.getString(2); row.accountUuid = r.getString(4); row.serviceOfferingUuid = r.getString(5); row.inCloudStack = true; }
            } }
        }
    }

    /**
     * The Hyper-V failover-cluster extension identifies an adopted guest by an integer VMID derived from its GUID
     * (first 8 bytes of SHA-256 of the lower-case GUID, big-endian, modulo 2147483646, plus 1) and stores that in
     * proxmox_vmid. A guest the extension created carries a random VMID that is not derivable from the GUID; such a
     * guest is not matched here (it needs the VMID marker in the VM notes, which the inventory does not report).
     */
    static String extensionVmid(String guid) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(guid.toLowerCase(Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long v = 0; for (int i = 0; i < 8; i++) { v = (v << 8) | (h[i] & 0xffL); }
            return Long.toString(Long.remainderUnsigned(v, 2147483646L) + 1);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
