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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Inject;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.hyperv.migration.HyperVMigrationService.StorageTier;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.vm.ExternalInstanceRehomeService;
import com.cloud.vm.ExternalInstanceRehomeService.RehomeRequest;
import com.cloud.vm.ExternalInstanceRehomeService.RehomeResult;
import com.cloud.vm.ExternalInstanceRehomeService.VolumeMove;
import com.cloud.vm.MigrationHoldService;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Connects the job to the server-owned hold, the rehome/adoption service and the engine. Mutating decisions are refused
 * unless both core services are present. The hold identity (VM id, VM UUID, job UUID) always comes from the saved job,
 * never from the request. Record handover after the engine reports a result runs from the poller and is idempotent.
 */
public class MigrationOrchestrator {
    // Same sets as the engine (flow.HOLD_REQUIRED / CREDS_REQUIRED). The engine refuses a mismatch, so drift fails closed.
    static final Set<String> HOLD = Set.of("prepare", "start_cutover", "continue_cutover", "force_poweroff", "restart_guest", "restart_resubmit",
            "finalize", "finalize_resume", "finalize_retry", "rollback", "rollback_cancel", "cleanup_ack", "resume_worker");
    static final Set<String> CREDENTIALS = Set.of("prepare", "start_cutover", "continue_cutover", "force_poweroff", "rollback", "rollback_cancel",
            "accept_boot", "retry_checks", "ip_restore", "restart_guest", "restart_resubmit", "restart_ran", "finalize");
    /**
     * resume_worker re-runs the lost worker step; the engine needs the WinRM credentials and binding when that step talks to
     * the source (flow.STEP_CREDS). Credentials are optional for it on the engine side and ignored for the other steps, so they
     * are always sent rather than guessing the step from a readback that could be stale.
     */
    static boolean needsCredentials(String name) { return CREDENTIALS.contains(name) || "resume_worker".equals(name); }
    /**
     * Decisions whose synchronous engine handler reads the source or Proxmox and writes the journal before answering. The
     * engine maps a safety-gate failure raised inside that handler to {@code conflict}, so for these a conflict is not proof
     * that nothing changed: it is read back like any other unknown outcome.
     */
    static final Set<String> SYNC_PROVIDER = Set.of("rollback_cancel", "accept_boot", "skip_ip_restore", "finalize");

    static boolean nothingChanged(String name, String code) {
        return EngineRefusal.NOTHING_CHANGED.contains(code) && !("conflict".equals(code) && SYNC_PROVIDER.contains(name));
    }
    /** Decisions after which the plan's tier/storage match is checked again by the core service. */
    private static final Set<String> REVALIDATE = Set.of("prepare", "start_cutover", "finalize");
    private static final ObjectMapper JSON = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private static final int DRAIN_ATTEMPTS = 30;
    private static final long DRAIN_PAUSE_MS = 2000;

    @Autowired(required = false) MigrationHoldService holds;
    @Autowired(required = false) ExternalInstanceRehomeService rehome;
    @Inject private NodeCatalog nodes;
    private final Map<String, String> lastFailure = new ConcurrentHashMap<>();

    boolean ready() { return holds != null && rehome != null; }

    /** The saved facts of one job. Everything the core services need is read here, under the job's own identity. */
    static final class Job {
        long id; long revision; String uuid, engine, access, host, phase, recordState, createdBy, source, sourceGuid, sourceCluster;
        Long vmId; int vmid; boolean archived; Map<String, Object> plan;
    }

    static Job load(Connection c, String uuid, boolean lock) throws SQLException {
        String sql = "SELECT j.id,j.uuid,j.engine_job_id,n.uuid,j.target_node,j.record_state,j.plan_json,j.created_by,j.cloudstack_vm_id,j.target_vmid,j.phase,j.archived,j.revision,"
                + "s.uuid,j.source_vm_guid,s.cluster_name FROM hvmig_job j JOIN hvmig_node_access n ON n.id=j.node_id JOIN hvmig_source s ON s.id=j.source_id WHERE j.uuid=?" + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, NodeCatalog.id(uuid));
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) { throw JobCatalog.unavailable(); }
                Job j = new Job();
                j.id = r.getLong(1); j.uuid = r.getString(2); j.engine = r.getString(3); j.access = r.getString(4); j.host = r.getString(5); j.recordState = r.getString(6);
                try { j.plan = JSON.readValue(r.getString(7), new TypeReference<Map<String, Object>>() { }); } catch (Exception e) { throw JobCatalog.unavailable(); }
                j.createdBy = r.getString(8); long vm = r.getLong(9); j.vmId = r.wasNull() ? null : vm; j.vmid = r.getInt(10); j.phase = r.getString(11); j.archived = r.getBoolean(12);
                j.revision = r.getLong(13); j.source = r.getString(14); j.sourceGuid = r.getString(15); j.sourceCluster = r.getString(16);
                return j;
            }
        }
    }

    static String token(String jobUuid) { return "hvmig:" + NodeCatalog.id(jobUuid); }

    static long one(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) { p.setObject(i + 1, args[i]); }
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) { throw JobCatalog.unavailable(); }
                long value = r.getLong(1);
                if (r.next()) { throw JobCatalog.unavailable(); }
                return value;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ before a decision

    /** Hold or guard in place before the engine hears about a provider-writing decision. */
    void beforeDecision(Connection c, Job j, String name) throws Exception {
        if (!ready()) { throw new IllegalStateException("Migration hold and rehome service unavailable. No action taken."); }
        if ("cleanup_ack".equals(name) && j.recordState == null) { throw new IllegalStateException("Wait for the CloudStack record handover to finish before cleanup."); }
        if (!HOLD.contains(name)) { return; }
        long host = one(c, "SELECT id FROM host WHERE uuid=? AND removed IS NULL", j.host);
        if (j.vmId != null) { managed(c, j, name, host); } else if ("prepare".equals(name)) { unmanaged(j, host); }
    }

    private void managed(Connection c, Job j, String name, long host) throws Exception {
        if (j.recordState != null) { return; } // handed over: only the engine's own cleanup remains
        String vmUuid = vmUuid(c, j);
        if (REVALIDATE.contains(name)) {
            List<String> blockers = rehome.preflight(request(c, j, vmUuid, host, 0, false, null));
            if (!blockers.isEmpty()) { throw new IllegalStateException("Not allowed: " + String.join("; ", blockers.subList(0, Math.min(3, blockers.size())))); }
        }
        if ("prepare".equals(name)) {
            MigrationHoldService.Hold hold = null;
            for (int i = 0; i < DRAIN_ATTEMPTS; i++) {
                hold = holds.acquire(j.vmId, vmUuid, j.uuid);
                if (hold.isHeld()) { break; }
                Thread.sleep(DRAIN_PAUSE_MS);
            }
            if (hold == null || !hold.isHeld()) { throw new IllegalStateException("The VM still has operations in flight. Answer again shortly; the hold stays in place."); }
            return;
        }
        MigrationHoldService.Hold hold = holds.get(j.vmId);
        if (hold == null || !j.uuid.equals(hold.jobUuid) || !vmUuid.equals(hold.vmUuid) || !(hold.isHeld() || hold.isRehomed())) {
            throw new IllegalStateException("The VM is not held by this job. No action taken.");
        }
    }

    private void unmanaged(Job j, long host) {
        String cluster = rehome.providerCluster(host);
        holds.guardUnmanagedSource(j.uuid, j.sourceCluster.toLowerCase(java.util.Locale.ROOT), j.sourceGuid);
        holds.guardUnmanagedSource(j.uuid, cluster, Integer.toString(j.vmid));
    }

    static String vmUuid(Connection c, Job j) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT uuid FROM vm_instance WHERE id=? AND removed IS NULL")) {
            p.setLong(1, j.vmId);
            try (ResultSet r = p.executeQuery()) { if (!r.next()) { throw JobCatalog.unavailable(); } return r.getString(1); }
        }
    }

    /** One volume move per planned disk; providerDisk is null before the target exists (preflight), the engine's slot afterwards. */
    static RehomeRequest request(Connection c, Job j, String vmUuid, long host, int targetVmid, boolean finalized, Map<String, String> slots) throws SQLException {
        List<VolumeMove> moves = new ArrayList<>();
        for (Object o : (List<?>) j.plan.get("disks")) {
            Map<?, ?> disk = (Map<?, ?>) o;
            String slot = slots == null ? null : slots.get((String) disk.get("sourceDiskId"));
            if (slots != null && slot == null) { throw new IllegalStateException("The engine reported no target slot for a planned disk"); }
            long offering = one(c, "SELECT id FROM disk_offering WHERE uuid=? AND removed IS NULL", NodeCatalog.id((String) disk.get("offeringUuid")));
            moves.add(new VolumeMove(NodeCatalog.id((String) disk.get("volumeUuid")), slot, offering));
        }
        return new RehomeRequest(j.vmId, vmUuid, j.uuid, host, targetVmid, finalized, moves);
    }

    // ------------------------------------------------------------------------------------------------ the engine request

    /** The complete engine arguments for a decision. Hold token and finalize payload are server-derived. */
    static Map<String, Object> engineArgs(Job j, String name, Long revision, String clientPayload, Map<String, Object> binding) {
        Map<String, Object> args = new HashMap<>();
        args.put("job", j.engine); args.put("decision", name); args.put("answer", "yes"); args.put("expected_revision", revision);
        if (HOLD.contains(name)) { args.put("hold_token", token(j.uuid)); }
        if (needsCredentials(name)) { args.putAll(binding); }
        Object payload = payload(j, name, clientPayload);
        if (payload != null) { args.put("payload", payload); }
        return args;
    }

    static Object payload(Job j, String name, String raw) {
        if ("finalize".equals(name)) {
            List<Map<String, Object>> disks = new ArrayList<>();
            for (Object o : (List<?>) j.plan.get("disks")) {
                Map<?, ?> d = (Map<?, ?>) o;
                disks.add(Map.of("disk_id", d.get("sourceDiskId"), "destination_tier", PlanCatalog.tierName(StorageTier.valueOf((String) d.get("storageTier"))),
                        "destination_storage", d.get("destinationStorage")));
            }
            return Map.of("disks", disks);
        }
        if ("ip_restore".equals(name)) {
            Map<String, Object> p;
            try { p = JSON.readValue(raw, new TypeReference<Map<String, Object>>() { }); } catch (Exception e) { throw new IllegalArgumentException("Choose the adapters to copy"); }
            if (p.size() != 2 || !(p.get("slot") instanceof String) || !((String) p.get("slot")).matches("net[0-9]{1,2}") || !(p.get("source_guid") instanceof String)) {
                throw new IllegalArgumentException("Choose the adapters to copy");
            }
            return Map.of("slot", p.get("slot"), "source_guid", NodeCatalog.id((String) p.get("source_guid")));
        }
        if (raw != null && !raw.isEmpty()) { throw new IllegalArgumentException("This decision takes no payload"); }
        return null;
    }

    /** Sends the decision. Returns the engine's job view. EngineRefusal is a refusal; see {@link #nothingChanged} before treating it as unapplied. */
    Map<?, ?> send(Job j, String name, Long revision, String payload) throws Exception {
        var target = nodes.target(j.access, j.host);
        try (var resolver = VaultSettings.open()) {
            var vault = new MigrationCredentialVault(resolver);
            var transport = new PinnedMigrationTransport();
            if (!needsCredentials(name)) {
                return (Map<?, ?>) transport.request(target, Map.of("version", 1, "op", "decide", "args", engineArgs(j, name, revision, payload, Map.of())), vault).get("result");
            }
            var saved = CandidateCatalog.source(j.source);
            var binding = new TrustedSourceBinding().inventoryArgs(new TrustedSourceBinding.InventorySelection(j.source), id -> saved.record);
            List<Map<?, ?>> out = new ArrayList<>();
            try (var credential = vault.winrm(UUID.fromString(j.source))) {
                credential.useSecret(chars -> {
                    var env = transport.request(target, Map.of("version", 1, "op", "decide", "args", engineArgs(j, name, revision, payload, binding),
                            "credentials", Map.of("winrm", Map.of("username", credential.username(), "password", chars))), vault);
                    var result = (Map<?, ?>) env.get("result");
                    MigrationCredentialVault.requireNoEcho(result, chars);
                    out.add(result);
                });
            }
            return out.get(0);
        }
    }

    /**
     * The engine refused a first preparation. Put the hold back (the core restores HA) only when a fresh engine readback still
     * shows the untouched plan at the same revision; anything else keeps the hold for review.
     */
    void undoPrepare(Job j) {
        try {
            var view = engineView(j);
            if (!"planned".equals(view.get("phase")) || !(view.get("revision") instanceof Number) || ((Number) view.get("revision")).longValue() != j.revision) { return; }
            if (j.vmId != null) {
                String vmUuid; try (Connection c = JobCatalog.db()) { vmUuid = vmUuid(c, j); }
                holds.releaseAfterRollback(j.vmId, vmUuid, j.uuid, true, true);
            } else { releaseGuards(j); }
        } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger(MigrationOrchestrator.class).warn("Hold release after a refused preparation needs review"); }
    }

    private Map<?, ?> engineView(Job j) throws Exception {
        try (var resolver = VaultSettings.open()) {
            var env = new PinnedMigrationTransport().request(nodes.target(j.access, j.host), Map.of("version", 1, "op", "job", "args", Map.of("job", j.engine)), new MigrationCredentialVault(resolver));
            return (Map<?, ?>) env.get("result");
        }
    }

    private void releaseGuards(Job j) {
        long host;
        try (Connection c = JobCatalog.db()) { host = one(c, "SELECT id FROM host WHERE uuid=? AND removed IS NULL", j.host); } catch (SQLException e) { throw JobCatalog.unavailable(); }
        holds.releaseSourceGuard(j.uuid, rehome.providerCluster(host), Integer.toString(j.vmid));
        holds.releaseSourceGuard(j.uuid, j.sourceCluster.toLowerCase(java.util.Locale.ROOT), j.sourceGuid);
    }

    // ------------------------------------------------------------------------------------------------ record handover (poller)

    /** Idempotent: safe to call every tick. Failures keep the hold and are reported once per distinct message. */
    void reconcile(String jobUuid) {
        if (!ready()) { return; }
        Job j;
        try (Connection c = JobCatalog.db()) { j = load(c, jobUuid, false); } catch (Exception e) { return; }
        if (j.recordState != null || !("completed".equals(j.phase) || "rolled_back".equals(j.phase))) { return; }
        boolean pushed = false;
        try {
            long user, account;
            try (Connection c = JobCatalog.db()) { user = Long.parseLong(j.createdBy); account = one(c, "SELECT account_id FROM user WHERE id=?", user); }
            CallContext.register(user, account); pushed = true;
            if ("rolled_back".equals(j.phase)) { afterRollback(j); } else if (j.vmId != null) { rehomeAndRelease(j); } else { adopt(j); }
            lastFailure.remove(j.uuid);
        } catch (Exception e) {
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (!why.equals(lastFailure.put(j.uuid, why))) {
                try (Connection c = JobCatalog.db()) { JobCatalog.event(c, j.id, "record_failed", "Record handover not completed; the hold stays and the step will retry: " + clip(why), "system"); } catch (SQLException ignored) { /* next tick */ }
            }
        } finally { if (pushed) { CallContext.unregister(); } }
    }

    static String clip(String s) { return s.length() > 300 ? s.substring(0, 300) : s; }

    private void mark(Job j, String state, String text) throws SQLException { mark(j, state, text, null); }

    private void mark(Job j, String state, String text, String adoptedVm) throws SQLException {
        try (Connection c = JobCatalog.db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement("UPDATE hvmig_job SET record_state=?,updated=NOW(),cloudstack_vm_id=COALESCE((SELECT id FROM vm_instance WHERE uuid=? AND removed IS NULL),cloudstack_vm_id) WHERE id=? AND record_state IS NULL")) {
                p.setString(1, state); p.setString(2, adoptedVm); p.setLong(3, j.id); p.executeUpdate();
                JobCatalog.event(c, j.id, "record_" + state, text, "system"); c.commit();
            } catch (SQLException e) { c.rollback(); throw e; }
        }
    }

    private void afterRollback(Job j) throws Exception {
        // The engine reports rolled_back only after the target is verified stopped and the source restored.
        if (j.vmId != null) {
            String vmUuid; try (Connection c = JobCatalog.db()) { vmUuid = vmUuid(c, j); }
            holds.releaseAfterRollback(j.vmId, vmUuid, j.uuid, true, true);
            mark(j, "released", "Rolled back. Hold released and the original HA setting restored.");
        } else {
            releaseGuards(j);
            mark(j, "released", "Rolled back. Source guards released.");
        }
        releaseCreateClaim(j);
    }

    // The create claim only stops a duplicate create while the outcome is unknown. Its primary key is the source VM, and nothing
    // ever deleted it, so a VM that was rolled back could never be planned again (found in the lab).
    private void releaseCreateClaim(Job j) throws SQLException {
        try (Connection c = JobCatalog.db(); PreparedStatement p = c.prepareStatement("DELETE FROM hvmig_create_claim WHERE job_uuid=?")) {
            p.setString(1, j.uuid); p.executeUpdate();
        }
    }

    private void rehomeAndRelease(Job j) throws Exception {
        Map<String, String> slots = engineSlots(j);
        String vmUuid; long host; RehomeRequest request;
        try (Connection c = JobCatalog.db()) {
            vmUuid = vmUuid(c, j); host = one(c, "SELECT id FROM host WHERE uuid=? AND removed IS NULL", j.host);
            request = request(c, j, vmUuid, host, j.vmid, true, slots);
        }
        RehomeResult result = rehome.rehome(request);
        holds.releaseAfterRehome(j.vmId, vmUuid, j.uuid);
        mark(j, "released", "VM record moved to Proxmox VMID " + result.targetVmid + " (" + result.volumes.size() + " volume(s)); hold released and the original HA setting restored.");
    }

    private void adopt(Job j) throws Exception {
        Map<?, ?> a = (Map<?, ?>) j.plan.get("answers");
        long host, offering, template, domain; String account;
        try (Connection c = JobCatalog.db()) {
            host = one(c, "SELECT id FROM host WHERE uuid=? AND removed IS NULL", j.host);
            offering = one(c, "SELECT id FROM service_offering WHERE uuid=? AND removed IS NULL", NodeCatalog.id((String) j.plan.get("serviceOffering")));
            template = one(c, "SELECT id FROM vm_template WHERE uuid=? AND removed IS NULL", NodeCatalog.id((String) j.plan.get("template")));
            domain = one(c, "SELECT domain_id FROM account WHERE uuid=? AND removed IS NULL", NodeCatalog.id((String) j.plan.get("owner")));
            try (PreparedStatement p = c.prepareStatement("SELECT account_name FROM account WHERE uuid=?")) {
                p.setString(1, (String) j.plan.get("owner"));
                try (ResultSet r = p.executeQuery()) { r.next(); account = r.getString(1); }
            }
        }
        releaseGuardIfHeld(j, rehome.providerCluster(host), Integer.toString(j.vmid));
        String name = (String) a.get("name");
        rehome.adoptUnmanaged(host, j.vmid, offering, template, account, domain, name, true);
        String vmUuid = rehome.adoptUnmanaged(host, j.vmid, offering, template, account, domain, name, false);
        releaseGuardIfHeld(j, j.sourceCluster.toLowerCase(java.util.Locale.ROOT), j.sourceGuid);
        mark(j, "adopted", "Adopted into CloudStack as " + vmUuid + " with the planned owner, offering and template.", vmUuid);
    }

    /**
     * The handover is retried every tick, and the Proxmox-side guard is released before the adoption (which a held guard would
     * refuse). A retry after a failed adoption must therefore find the guard already gone (found in the lab: a NIC mismatch on the
     * first attempt made every later attempt fail on the release). Only this job's own guard is ever released.
     */
    private void releaseGuardIfHeld(Job j, String cluster, String vmid) throws SQLException {
        boolean held;
        try (Connection c = JobCatalog.db(); PreparedStatement p = c.prepareStatement("SELECT 1 FROM external_migration_source_guards WHERE provider_cluster=? AND provider_vmid=? AND BINARY job_uuid=BINARY ?")) {
            p.setString(1, cluster); p.setString(2, vmid); p.setString(3, j.uuid);
            try (ResultSet r = p.executeQuery()) { held = r.next(); }
        }
        if (held) { holds.releaseSourceGuard(j.uuid, cluster, vmid); }
    }

    /** Source disk id to Proxmox slot, from the engine's readback of the finished job. */
    private Map<String, String> engineSlots(Job j) throws Exception {
        var view = engineView(j);
        if (!"completed".equals(view.get("phase"))) { throw new IllegalStateException("The engine no longer reports the job as completed"); }
        Map<String, String> slots = new HashMap<>();
        for (Object o : (List<?>) view.get("target_disks")) {
            Map<?, ?> d = (Map<?, ?>) o;
            if (!(d.get("disk_id") instanceof String) || !(d.get("slot") instanceof String) || !((String) d.get("slot")).matches("(scsi|sata|ide|virtio)[0-9]{1,2}")
                    || slots.put((String) d.get("disk_id"), (String) d.get("slot")) != null) { throw new IllegalStateException("The engine reported an unusable disk mapping"); }
        }
        return slots;
    }
}
