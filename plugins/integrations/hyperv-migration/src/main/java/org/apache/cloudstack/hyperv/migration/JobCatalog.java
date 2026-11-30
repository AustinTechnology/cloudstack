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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import com.cloud.alert.AlertManager;
import org.apache.cloudstack.alert.AlertService;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.db.GlobalLock;

/** Tracks only records created by this plugin. Never imports engine jobs or retries an uncertain write. */
public class JobCatalog implements PluggableService {
    @Inject private NodeCatalog nodes;
    @Inject private MigrationOrchestrator orchestrator;
    @Inject private AlertManager alerts;
    private ScheduledExecutorService timer;
    private static final AlertService.AlertType ALERT = AlertService.AlertType.generateAlert((short) 123, "ALERT.HYPERV.MIGRATION");
    @Override
    public List<Class<?>> getCommands() {
        return List.of(GetHyperVMigrationDecisionCmd.class, DecideHyperVMigrationJobCmd.class, ListHyperVMigrationJobsCmd.class, ListHyperVMigrationJobEventsCmd.class,
                ArchiveHyperVMigrationJobCmd.class, RestoreHyperVMigrationJobCmd.class);
    }

    public void start() {
        try (InputStream in = JobCatalog.class.getResourceAsStream("schema.sql"); Connection c = db(); var ddl = c.createStatement()) {
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)^--.*$", "");
            for (String statement : script.split(";")) { if (!statement.isBlank()) { ddl.execute(statement); } }
            ensureColumn(c, "worker_status", "varchar(24) DEFAULT NULL");
            ensureColumn(c, "requires_hold", "tinyint(1) NOT NULL DEFAULT 0");
            ensureColumn(c, "record_state", "varchar(16) DEFAULT NULL");
            ensureColumn(c, "source_vm_name", "varchar(128) DEFAULT NULL");
        } catch (Exception e) { throw new IllegalStateException("Migration schema unavailable"); }
        timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "HyperVMigrationPoller"); t.setDaemon(true); return t; });
        timer.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override protected void runInContext() {
                GlobalLock lock = GlobalLock.getInternLock("hyperv.migration.poll");
                try { if (lock.lock(0)) { try { poll(); } finally { lock.unlock(); } } }
                catch (Exception e) { logger.warn("Migration job refresh unavailable"); }
                finally { lock.releaseRef(); }
            }
        }, 15, 15, TimeUnit.SECONDS);
    }
    private static void ensureColumn(Connection c, String name, String type) throws SQLException {
        try (var q=c.prepareStatement("SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='hvmig_job' AND column_name=?")) {
            q.setString(1,name); try(var r=q.executeQuery()) { if(r.next()) { return; } }
        }
        // Another management server can add the same column during startup.
        try(var ddl=c.createStatement()) { ddl.execute("ALTER TABLE hvmig_job ADD COLUMN " + name + " " + type); }
        catch(SQLException e) { if(e.getErrorCode()!=1060) { throw e; } }
    }
    public void stop() { if (timer != null) { timer.shutdownNow(); } }

    public List<JobResponse> list(String uuid, boolean archived) {
        SourceCatalog.requireAdmin();
        List<JobResponse> rows = new ArrayList<>();
        String sql = "SELECT j.uuid,j.phase,j.source_vm_guid,s.name,j.target_node,j.target_vmid,j.revision,j.pending_decision,j.archived,j.worker_status,j.requires_hold,"
                + "j.record_state,j.pending_record_op,TIMESTAMPDIFF(SECOND,j.updated,NOW()),j.target_cluster_uuid,j.source_vm_name,j.plan_json,h.name,cl.name "
                + "FROM hvmig_job j JOIN hvmig_source s ON s.id=j.source_id LEFT JOIN host h ON h.uuid=j.target_node LEFT JOIN cluster cl ON cl.uuid=j.target_cluster_uuid WHERE 1=1"
                + (archived ? "" : " AND j.archived=0") + (uuid == null ? "" : " AND j.uuid=?") + " ORDER BY j.id DESC";
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(sql)) {
            if (uuid != null) { p.setString(1, NodeCatalog.id(uuid)); }
            try (ResultSet r = p.executeQuery()) { while (r.next()) {
                JobResponse j = new JobResponse(); j.id = r.getString(1); j.phase = r.getString(2); j.sourceGuid = r.getString(3); j.sourceName = r.getString(4);
                j.targetNode = r.getString(5); j.targetVmid = r.getInt(6); j.revision = r.getLong(7); j.pendingDecision = r.getString(8); j.archived = r.getBoolean(9); j.workerStatus = r.getString(10); j.requiresHold = r.getBoolean(11);
                j.status = JobStatus.of(j.phase, j.pendingDecision, j.workerStatus, r.getString(12), r.getString(13), r.getLong(14)).label();
                j.targetClusterId = r.getString(15); j.sourceVmName = vmName(r.getString(16), r.getString(17)); j.targetNodeName = r.getString(18); j.targetClusterName = r.getString(19);
                rows.add(j);
            } }
        } catch (SQLException e) { throw unavailable(); }
        return rows;
    }

    /** The Hyper-V VM name: recorded at planning; jobs created before that fall back to the target name in the saved plan (which defaults to it). */
    static String vmName(String recorded, String planJson) {
        if (recorded != null && !recorded.isBlank()) { return recorded; }
        try {
            var answers = new com.fasterxml.jackson.databind.ObjectMapper().readTree(planJson).path("answers").path("name");
            return answers.isTextual() ? answers.asText() : null;
        } catch (Exception e) { return null; }
    }

    public List<HistoryResponse> history(String uuid) {
        SourceCatalog.requireAdmin();
        List<HistoryResponse> rows = new ArrayList<>();
        try (Connection c = db(); PreparedStatement p = c.prepareStatement("SELECT e.id,e.event_type,e.description,e.created,e.username FROM hvmig_job_event e JOIN hvmig_job j ON j.id=e.job_id WHERE j.uuid=? ORDER BY e.id DESC")) {
            p.setString(1, NodeCatalog.id(uuid));
            try (ResultSet r = p.executeQuery()) { while (r.next()) {
                HistoryResponse e = new HistoryResponse(); e.id = r.getLong(1); e.type = r.getString(2); e.description = r.getString(3); e.created = r.getString(4); e.username = r.getString(5); rows.add(e);
            } }
        } catch (SQLException e) { throw unavailable(); }
        return rows;
    }

    static Connection db() throws SQLException { return TransactionLegacy.getStandaloneConnectionWithException(); }
    static IllegalStateException unavailable() { return new IllegalStateException("Migration job state is unavailable"); }
    static void event(Connection c, long id, String type, String description, String actor) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO hvmig_job_event(job_id,event_type,description,username,created) VALUES(?,?,?,?,NOW())")) {
            p.setLong(1, id); p.setString(2, type); p.setString(3, description); p.setString(4, actor); p.executeUpdate();
        }
    }
    private static final String ROUTE = "SELECT j.id,j.uuid,n.uuid,j.target_node,j.engine_job_id,c.data_center_id FROM hvmig_job j JOIN hvmig_node_access n ON n.id=j.node_id JOIN cluster c ON c.uuid=n.cluster_uuid ";
    static final class Route {
        final long id, zone; final String uuid, node, host, engine;
        Route(ResultSet r) throws SQLException { id = r.getLong(1); uuid = r.getString(2); node = r.getString(3); host = r.getString(4); engine = r.getString(5); zone = r.getLong(6); }
    }

    private static final Map<String, String> QUESTIONS = Map.ofEntries(
            Map.entry("prepare", "Mounts the VHDX shares read-only on this node and creates the Proxmox VM powered off (no autostart, no HA, protection on). The Hyper-V VM is not touched."),
            Map.entry("start_cutover", "Shuts the Hyper-V VM down (graceful, up to 5 minutes), stops it restarting on Hyper-V, then starts the Proxmox VM with the same MACs. The VM is offline meanwhile."),
            Map.entry("continue_cutover", "Re-verifies the source is off/fenced and continues from the journal. Nothing already done is repeated."),
            Map.entry("force_poweroff", "The graceful shutdown did not finish. This powers the source off like pulling the plug."),
            Map.entry("retry_checks", "Checks again (guest-agent boot detection, Windows IP read, or restart wait). Never re-issues a restart or a guest change."),
            Map.entry("accept_boot", "Confirms from the console that the guest booted and services work. For E1000 plans it also confirms guest NIC MTU 1500."),
            Map.entry("confirm_mtu", "E1000 adapters ignore the Proxmox MTU; confirm inside the guest that MTU is 1500."),
            Map.entry("ip_restore", "Copies the static IPv4 settings from the chosen hidden Hyper-V adapter to the new adapter, with backup and readback verification."),
            Map.entry("skip_ip_restore", "Leaves networking to be handled manually. Recorded as skipped, not restored."),
            Map.entry("restart_guest", "Restarts Windows once so the new settings and hardware apply, then waits for the guest agent."),
            Map.entry("restart_resubmit", "An earlier restart request was interrupted. Use only after checking Proxmox task history shows no reboot task."),
            Map.entry("restart_ran", "Records that Proxmox ran the interrupted restart and waits for the guest to return."),
            Map.entry("restart_confirm", "You checked the console: Windows is back up after the restart."),
            Map.entry("decline_restart", "Skip the optional restart and continue to finalization."),
            Map.entry("finalize", "Live-migrates all disks onto Proxmox production storage. After authorization automatic rollback to Hyper-V is no longer possible."),
            Map.entry("finalize_resume", "Follows the saved Proxmox task IDs; never guesses."),
            Map.entry("finalize_retry", "Only after authoritative checks show no task or block job is running and each disk is original or verified destination."),
            Map.entry("rollback", "Stops the Proxmox VM, verifies it stopped, then restores the Hyper-V VM. Anything written on Proxmox is lost."),
            Map.entry("rollback_cancel", "Continues the migration with the clustered source role still offline."),
            Map.entry("cleanup_ack", "Removes only verified unused temporary QCOW2 volumes, restores VM protection, keeps final disks and the audit journal, then hides the job."),
            Map.entry("ack_finished", "Hides the job. No disks, overlays or VMs are deleted."),
            Map.entry("resume_worker", "The detached worker is gone or never started. Re-runs the same step from the journal; ambiguous provider outcomes still stop for review."));

    public DecisionResponse decision(String uuid) {
        SourceCatalog.requireAdmin();
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(ROUTE + "WHERE j.uuid=?")) {
            p.setString(1, NodeCatalog.id(uuid));
            Route route;
            try (ResultSet r = p.executeQuery()) { if (!r.next()) { throw unavailable(); } route = new Route(r); }
            if (route.engine.startsWith("pending:")) { throw unavailable(); }
            try (var resolver = VaultSettings.open()) {
                var envelope = new PinnedMigrationTransport().request(nodes.target(route.node, route.host), Map.of("version", 1, "op", "job", "args", Map.of("job", route.engine)), new MigrationCredentialVault(resolver));
                var row = (Map<?, ?>) envelope.get("result"); apply(route, row);
                DecisionResponse response = new DecisionResponse();
                response.defaultChoice = "no"; response.choices = List.of("no", "yes"); response.requiresConfirmation = true;
                response.revision = ((Number) row.get("revision")).longValue();
                Object pending = row.get("pending_decision");
                if (pending instanceof Map) {
                    String name = (String) ((Map<?, ?>) pending).get("decision");
                    if (!QUESTIONS.containsKey(name)) { throw unavailable(); }
                    response.name = name; response.explanation = QUESTIONS.get(name);
                    if ("ip_restore".equals(name)) { response.reviewData = review(((Map<?, ?>) pending).get("review")); }
                    response.alternatives = new ArrayList<>();
                    for (String alternative : alternatives(pending)) { response.alternatives.add(Map.of("name", alternative, "explanation", QUESTIONS.get(alternative))); }
                }
                // Affirmative answers need the server-owned hold and the rehome service; without them the UI keeps them disabled.
                response.guardReady = orchestrator.ready();
                return response;
            }
        } catch (Exception e) {
            // Operator diagnostics only: exception type and throw site, never the message.
            StackTraceElement[] frames = e.getStackTrace(); String at = frames.length == 0 ? "" : frames[0] + (frames.length > 1 ? " <- " + frames[1] : "");
            org.apache.logging.log4j.LogManager.getLogger(JobCatalog.class).warn("Hyper-V migration decision unavailable: {} at {}", e.getClass().getSimpleName(), at);
            throw unavailable(); }
    }

    static List<Map<String, String>> review(Object raw) {
        List<Map<String, String>> rows = new ArrayList<>();
        if (!(raw instanceof Map)) { return rows; }
        for (String kind : List.of("hidden", "destinations")) {
            Object adapters = ((Map<?, ?>) raw).get(kind);
            if (!(adapters instanceof List) || ((List<?>) adapters).size() > 64) { throw unavailable(); }
            for (Object entry : (List<?>) adapters) {
                var adapter = (Map<?, ?>) entry; String guid = NodeCatalog.id((String) adapter.get("guid"));
                String mac = (String) adapter.get("mac"); if (mac == null || !mac.matches("(?i)([a-f0-9]{2}:){5}[a-f0-9]{2}")) { throw unavailable(); }
                List<String> addresses = new ArrayList<>();
                for (Object address : (List<?>) adapter.get("addresses")) {
                    String[] parts = ((String) address).split("/", -1);
                    if (parts.length != 2 || !parts[1].matches("[0-9]{1,2}") || Integer.parseInt(parts[1]) > 32) { throw unavailable(); }
                    addresses.add(NodeCatalog.ips(parts[0]) + "/" + parts[1]);
                }
                String slot = adapter.get("slot") instanceof String && ((String) adapter.get("slot")).matches("net[0-9]{1,2}") ? (String) adapter.get("slot") : "";
                rows.add(Map.of("kind", kind, "guid", guid, "mac", mac, "addresses", String.join(", ", addresses), "slot", slot));
            }
        }
        return rows;
    }

    /** The engine's alternatives to its pending decision (e.g. rollback during cutover). Unknown names make the view unusable. */
    static List<String> alternatives(Object pending) {
        if (!(pending instanceof Map)) { return List.of(); }
        Object raw = ((Map<?, ?>) pending).get("alternatives");
        if (raw == null) { return List.of(); }
        if (!(raw instanceof List) || ((List<?>) raw).size() > 8) { throw unavailable(); }
        List<String> names = new ArrayList<>();
        for (Object o : (List<?>) raw) {
            if (!(o instanceof String) || !QUESTIONS.containsKey(o) || o.equals(((Map<?, ?>) pending).get("decision")) || names.contains(o)) { throw unavailable(); }
            names.add((String) o);
        }
        return names;
    }

    /**
     * The pending decision that {@code name} answers in an engine job view: itself, or the decision it is an alternative to.
     * Only a view at exactly {@code revision} counts.
     */
    static String pendingFor(Map<?, ?> row, String name, long revision) {
        Object pending = row.get("pending_decision");
        if (!(row.get("revision") instanceof Number) || ((Number) row.get("revision")).longValue() != revision || !(pending instanceof Map)) {
            throw new IllegalStateException("The decision is no longer current");
        }
        Object primary = ((Map<?, ?>) pending).get("decision");
        if (name.equals(primary) || alternatives(pending).contains(name)) { return (String) primary; }
        throw new IllegalStateException("The decision is no longer current");
    }

    /** Alternatives are not mirrored; confirm one from a fresh engine readback at the caller's revision. */
    private String confirmAlternative(String uuid, String name, long revision) {
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(ROUTE + "WHERE j.uuid=? AND j.revision=? AND j.archived=0 AND j.pending_record_op IS NULL")) {
            p.setString(1, NodeCatalog.id(uuid)); p.setLong(2, revision);
            Route route;
            try (ResultSet r = p.executeQuery()) { if (!r.next()) { throw new IllegalStateException("The decision is no longer current"); } route = new Route(r); }
            if (route.engine.startsWith("pending:")) { throw new IllegalStateException("The decision is no longer current"); }
            Map<?, ?> row;
            try (var resolver = VaultSettings.open()) {
                row = (Map<?, ?>) new PinnedMigrationTransport().request(nodes.target(route.node, route.host), Map.of("version", 1, "op", "job", "args", Map.of("job", route.engine)), new MigrationCredentialVault(resolver)).get("result");
            }
            apply(route, row);
            return pendingFor(row, name, revision);
        } catch (IllegalStateException e) { throw e; } catch (Exception e) { throw unavailable(); }
    }

    private String storedPending(String uuid, long revision) {
        try (Connection c = db(); PreparedStatement p = c.prepareStatement("SELECT pending_decision FROM hvmig_job WHERE uuid=? AND revision=? AND archived=0")) {
            p.setString(1, NodeCatalog.id(uuid)); p.setLong(2, revision);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getString(1) : null; }
        } catch (SQLException e) { throw unavailable(); }
    }

    public JobResponse decide(String uuid, String name, String answer, Long revision, String payload) {
        SourceCatalog.requireAdmin();
        if (name == null || !QUESTIONS.containsKey(name) || !("no".equals(answer) || "yes".equals(answer)) || revision == null || revision < 0) {
            throw new IllegalArgumentException("Select one current decision and answer");
        }
        String actor = Long.toString(CallContext.current().getCallingUserId());
        String primary = name.equals(storedPending(uuid, revision)) ? name : confirmAlternative(uuid, name, revision);
        String label = name.equals(primary) ? name : name + " (instead of " + primary + ")";
        MigrationOrchestrator.Job job;
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement("SELECT id FROM hvmig_job WHERE uuid=? AND revision=? AND pending_decision=? AND archived=0 AND pending_record_op IS NULL FOR UPDATE")) {
                p.setString(1, NodeCatalog.id(uuid)); p.setLong(2, revision); p.setString(3, primary);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) { throw new IllegalStateException("The decision is no longer current"); }
                    if ("no".equals(answer)) {
                        // A negative answer is an audit entry, not authority to advance or contact a provider.
                        event(c, r.getLong(1), "decision", label + ": declined", actor); c.commit();
                        return list(uuid, true).get(0);
                    }
                }
                job = MigrationOrchestrator.load(c, uuid, false);
                // The intent excludes a second administrator, the poller's mirror and archive/restore until the engine answer is read back.
                try (PreparedStatement u = c.prepareStatement("UPDATE hvmig_job SET pending_record_op='decide',updated=NOW() WHERE id=?")) { u.setLong(1, job.id); u.executeUpdate(); }
                event(c, job.id, "decision", label + ": confirmed", actor); c.commit();
            } catch (Exception e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw unavailable(); }
        try (Connection c = db()) { orchestrator.beforeDecision(c, job, name); }
        catch (Exception e) { release(job, "blocked before the engine: " + MigrationOrchestrator.clip(String.valueOf(e.getMessage()))); throw new IllegalStateException(MigrationOrchestrator.clip(String.valueOf(e.getMessage()))); }
        Map<?, ?> view;
        try { view = orchestrator.send(job, name, revision, payload); }
        catch (EngineRefusal e) {
            if (!MigrationOrchestrator.nothingChanged(name, e.code())) { throw unconfirmed(job, name); }
            if ("prepare".equals(name)) { orchestrator.undoPrepare(job); }
            release(job, "refused by the engine (" + e.code() + "); nothing changed");
            throw new IllegalStateException("The engine refused the decision (" + e.code() + "). Nothing changed.");
        }
        catch (IllegalArgumentException e) { release(job, "rejected before sending"); throw e; }
        catch (Exception e) { throw unconfirmed(job, name); }
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(ROUTE + "WHERE j.uuid=?")) {
            p.setString(1, uuid);
            try (ResultSet r = p.executeQuery()) { if (r.next()) { apply(new Route(r), view); } }
        } catch (Exception e) { /* the poller reads the same journal back */ }
        return list(uuid, true).get(0);
    }

    /** The outcome is unknown: keep the intent (it blocks resubmission) until the poller reads the engine journal back. */
    private static IllegalStateException unconfirmed(MigrationOrchestrator.Job job, String name) {
        try (Connection c = db()) { event(c, job.id, "decision_unconfirmed", name + ": outcome unknown; waiting for the engine readback", "system"); } catch (SQLException ignored) { /* the intent already blocks */ }
        return new IllegalStateException("Decision outcome is awaiting readback. Do not resubmit it.");
    }

    private void release(MigrationOrchestrator.Job job, String why) {
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement u = c.prepareStatement("UPDATE hvmig_job SET pending_record_op=NULL,updated=NOW() WHERE id=? AND pending_record_op='decide'")) {
                u.setLong(1, job.id); u.executeUpdate(); event(c, job.id, "decision_not_applied", why, "system"); c.commit();
            } catch (SQLException e) { c.rollback(); throw e; }
        } catch (SQLException e) { org.apache.logging.log4j.LogManager.getLogger(JobCatalog.class).warn("Migration decision intent needs review"); }
    }

    public JobResponse recordChange(String uuid, String op, String answer, Long revision) {
        SourceCatalog.requireAdmin(); NodeCatalog.id(uuid);
        if (!("archive".equals(op) || "restore".equals(op)) || !"yes".equals(answer) || revision == null || revision < 0) { throw new IllegalArgumentException("Confirm the operation at the current revision"); }
        Route route;
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement(ROUTE + "WHERE j.uuid=? AND j.archived=? AND j.revision=? AND j.pending_record_op IS NULL FOR UPDATE")) {
                p.setString(1, uuid); p.setBoolean(2, "restore".equals(op)); p.setLong(3, revision);
                try (ResultSet r = p.executeQuery()) { if (!r.next()) { throw new IllegalStateException("Refresh the job before deciding"); } route = new Route(r); }
                try (PreparedStatement u = c.prepareStatement("UPDATE hvmig_job SET pending_record_op=? WHERE id=?")) { u.setString(1, op); u.setLong(2, route.id); u.executeUpdate(); }
                event(c, route.id, "record_intent", op + " requested", Long.toString(CallContext.current().getCallingUserId())); c.commit();
            } catch (Exception e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw unavailable(); }
        try (var resolver = VaultSettings.open()) {
            var vault = new MigrationCredentialVault(resolver);
            var target = nodes.target(route.node, route.host);
            new PinnedMigrationTransport().request(target, Map.of("version", 1, "op", op, "args", Map.of("job", route.engine, "answer", "yes", "expected_revision", revision)), vault);
            var envelope = new PinnedMigrationTransport().request(target, Map.of("version", 1, "op", "job", "args", Map.of("job", route.engine)), vault);
            apply(route, (Map<?, ?>) envelope.get("result"));
        } catch (Exception e) { throw new IllegalStateException("Record operation is awaiting readback. Do not resubmit it."); }
        return list(uuid, true).get(0);
    }

    private static boolean staleIntent(Connection c, long id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT 1 FROM hvmig_job WHERE id=? AND updated < NOW() - INTERVAL 2 MINUTE")) { p.setLong(1, id); try (ResultSet r = p.executeQuery()) { return r.next(); } }
    }

    void poll() throws SQLException {
        Map<String, List<Route>> groups = new HashMap<>();
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(ROUTE + "WHERE (j.archived=0 OR j.pending_record_op IS NOT NULL OR (j.record_state IS NULL AND j.phase IN ('completed','rolled_back'))) AND (j.pending_record_op IS NULL OR j.pending_record_op<>'create')"); ResultSet r = p.executeQuery()) {
            while (r.next()) { Route route = new Route(r); groups.computeIfAbsent(route.node + ":" + route.host, k -> new ArrayList<>()).add(route); }
        }
        for (List<Route> group : groups.values()) {
            Route first = group.get(0);
            try (var resolver = VaultSettings.open()) {
                var env = new PinnedMigrationTransport().request(nodes.target(first.node, first.host), Map.of("version", 1, "op", "jobs", "args", Map.of("include_archived", true)), new MigrationCredentialVault(resolver));
                Map<String, Route> known = new HashMap<>(); group.forEach(r -> known.put(r.engine, r));
                for (Object item : (List<?>) ((Map<?, ?>) env.get("result")).get("jobs")) {
                    if (item instanceof Map) { Map<?, ?> row = (Map<?, ?>) item; Route route = known.get(row.get("job")); if (route != null) { apply(route, row); orchestrator.reconcile(route.uuid); } }
                }
            } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger(JobCatalog.class).warn("Migration node refresh unavailable"); }
        }
    }

    private void apply(Route route, Map<?, ?> row) throws SQLException {
        if (!route.engine.equals(row.get("job")) || !(row.get("revision") instanceof Number) || !(row.get("archived") instanceof Boolean)) { throw unavailable(); }
        long revision = ((Number) row.get("revision")).longValue(); String phase = (String) row.get("phase"); boolean archived = (boolean) row.get("archived");
        Object raw = row.get("pending_decision"); if (raw instanceof Map) { raw = ((Map<?, ?>) raw).get("decision"); }
        String decision = (String) raw;
        if (!row.containsKey("pending_decision")) { throw unavailable(); }
        Object pending = row.get("pending_decision");
        Object hold = pending instanceof Map ? ((Map<?, ?>) pending).get("requires_hold_token") : row.get("requires_hold_token");
        if (decision != null && !(hold instanceof Boolean)) { throw unavailable(); }
        boolean requiresHold = Boolean.TRUE.equals(hold);
        Object worker = row.get("worker") instanceof Map ? ((Map<?, ?>) row.get("worker")).get("status") : row.get("worker_status");
        if (worker != null && !List.of("launching", "running", "finished", "stopped", "lost", "launch_failed").contains(worker)) { throw unavailable(); }
        String status = (String) worker;
        if (phase == null || !List.of("planned", "creating_target", "target_created", "shutdown_requested", "source_off", "overlays_ready", "target_starting", "boot_check", "ready", "finalizing", "finalize_failed", "rollback_requested", "rolled_back", "cancelled", "completed", "CORRUPT").contains(phase) || (decision != null && !QUESTIONS.containsKey(decision))) { throw unavailable(); }
        boolean alert;
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement("SELECT revision,phase,pending_decision,pending_record_op,archived,worker_status,requires_hold FROM hvmig_job WHERE id=? FOR UPDATE")) {
                p.setLong(1, route.id);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next() || revision < r.getLong(1)) { c.rollback(); return; }
                    String intent = r.getString(4);
                    boolean resolved = intent != null && revision > r.getLong(1) && ("decide".equals(intent) || archived == "archive".equals(intent));
                    // A decision whose request never reached the engine leaves the revision and pending decision unchanged; free it after a grace period.
                    boolean unapplied = "decide".equals(intent) && revision == r.getLong(1) && java.util.Objects.equals(decision, r.getString(3)) && staleIntent(c, route.id);
                    if (revision == r.getLong(1) && phase.equals(r.getString(2)) && archived == r.getBoolean(5) && java.util.Objects.equals(decision, r.getString(3)) && java.util.Objects.equals(status, r.getString(6)) && requiresHold == r.getBoolean(7) && !unapplied) { c.rollback(); return; }
                    alert = (("lost".equals(status) || "launch_failed".equals(status)) && !status.equals(r.getString(6))) || (!phase.equals(r.getString(2)) && (phase.contains("fail") || "CORRUPT".equals(phase))) || (decision != null && !decision.equals(r.getString(3)));
                    try (PreparedStatement u = c.prepareStatement("UPDATE hvmig_job SET phase=?,pending_decision=?,revision=?,archived=?,pending_record_op=?,worker_status=?,requires_hold=?,updated=NOW() WHERE id=?")) {
                        u.setString(1, phase); u.setString(2, decision); u.setLong(3, revision); u.setBoolean(4, archived); u.setString(5, resolved || unapplied ? null : intent); u.setString(6, status); u.setBoolean(7, requiresHold); u.setLong(8, route.id); u.executeUpdate();
                    }
                    event(c, route.id, "engine_readback", "Phase: " + phase + (decision == null ? "" : "; decision: " + decision) + (status == null ? "" : "; worker: " + status) + (archived ? "; archived" : ""), "engine");
                }
                c.commit();
            } catch (Exception e) { c.rollback(); throw e; }
        }
        if (alert) { alerts.sendAlert(ALERT, route.zone, null, "Hyper-V migration requires attention", "Review migration job " + route.uuid); }
    }
}
