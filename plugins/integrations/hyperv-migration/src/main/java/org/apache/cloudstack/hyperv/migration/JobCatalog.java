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

/** Tracks only records created by this plugin. Never imports engine jobs or retries an uncertain write. */
public class JobCatalog implements PluggableService {
    @Inject private NodeCatalog nodes;
    @Inject private AlertManager alerts;
    private ScheduledExecutorService timer;
    private static final AlertService.AlertType ALERT = AlertService.AlertType.generateAlert((short) 121, "ALERT.HYPERV.MIGRATION");
    @Override
    public List<Class<?>> getCommands() {
        return List.of(ListHyperVMigrationJobsCmd.class, ListHyperVMigrationJobEventsCmd.class,
                ArchiveHyperVMigrationJobCmd.class, RestoreHyperVMigrationJobCmd.class);
    }

    public void start() {
        timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "HyperVMigrationPoller"); t.setDaemon(true); return t; });
        timer.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override protected void runInContext() {
                try { poll(); } catch (Exception e) { logger.warn("Migration job refresh unavailable"); }
            }
        }, 15, 15, TimeUnit.SECONDS);
    }
    public void stop() { if (timer != null) { timer.shutdownNow(); } }

    public List<JobResponse> list(String uuid, boolean archived) {
        SourceCatalog.requireAdmin();
        List<JobResponse> rows = new ArrayList<>();
        String sql = "SELECT j.uuid,j.phase,j.source_vm_guid,s.name,j.target_node,j.target_vmid,j.revision,j.pending_decision,j.archived FROM hvmig_job j JOIN hvmig_source s ON s.id=j.source_id WHERE 1=1"
                + (archived ? "" : " AND j.archived=0") + (uuid == null ? "" : " AND j.uuid=?") + " ORDER BY j.id DESC";
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(sql)) {
            if (uuid != null) { p.setString(1, NodeCatalog.id(uuid)); }
            try (ResultSet r = p.executeQuery()) { while (r.next()) {
                JobResponse j = new JobResponse(); j.id = r.getString(1); j.phase = r.getString(2); j.sourceGuid = r.getString(3); j.sourceName = r.getString(4);
                j.targetNode = r.getString(5); j.targetVmid = r.getInt(6); j.revision = r.getLong(7); j.pendingDecision = r.getString(8); j.archived = r.getBoolean(9); rows.add(j);
            } }
        } catch (SQLException e) { throw unavailable(); }
        return rows;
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
    private static final class Route {
        final long id, zone; final String uuid, node, host, engine;
        Route(ResultSet r) throws SQLException { id = r.getLong(1); uuid = r.getString(2); node = r.getString(3); host = r.getString(4); engine = r.getString(5); zone = r.getLong(6); }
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

    void poll() throws SQLException {
        Map<String, List<Route>> groups = new HashMap<>();
        try (Connection c = db(); PreparedStatement p = c.prepareStatement(ROUTE + "WHERE j.archived=0 OR j.pending_record_op IS NOT NULL"); ResultSet r = p.executeQuery()) {
            while (r.next()) { Route route = new Route(r); groups.computeIfAbsent(route.node + ":" + route.host, k -> new ArrayList<>()).add(route); }
        }
        for (List<Route> group : groups.values()) {
            Route first = group.get(0);
            try (var resolver = VaultSettings.open()) {
                var env = new PinnedMigrationTransport().request(nodes.target(first.node, first.host), Map.of("version", 1, "op", "jobs", "args", Map.of("include_archived", true)), new MigrationCredentialVault(resolver));
                Map<String, Route> known = new HashMap<>(); group.forEach(r -> known.put(r.engine, r));
                for (Object item : (List<?>) ((Map<?, ?>) env.get("result")).get("jobs")) {
                    if (item instanceof Map) { Map<?, ?> row = (Map<?, ?>) item; Route route = known.get(row.get("job")); if (route != null) { apply(route, row); } }
                }
            } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger(JobCatalog.class).warn("Migration node refresh unavailable"); }
        }
    }

    private void apply(Route route, Map<?, ?> row) throws SQLException {
        if (!route.engine.equals(row.get("job")) || !(row.get("revision") instanceof Number) || !(row.get("archived") instanceof Boolean)) { throw unavailable(); }
        long revision = ((Number) row.get("revision")).longValue(); String phase = (String) row.get("phase"); boolean archived = (boolean) row.get("archived");
        Object raw = row.get("pending_decision"); if (raw instanceof Map) { raw = ((Map<?, ?>) raw).get("decision"); }
        String decision = (String) raw;
        if (phase == null || !phase.matches("[a-z_]{1,64}") || (decision != null && !decision.matches("[a-z_]{1,64}"))) { throw unavailable(); }
        boolean alert;
        try (Connection c = db()) {
            c.setAutoCommit(false);
            try (PreparedStatement p = c.prepareStatement("SELECT revision,phase,pending_decision,pending_record_op,archived FROM hvmig_job WHERE id=? FOR UPDATE")) {
                p.setLong(1, route.id);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next() || revision < r.getLong(1)) { c.rollback(); return; }
                    if (!row.containsKey("pending_decision")) { decision = r.getString(3); }
                    String intent = r.getString(4);
                    boolean resolved = intent != null && revision > r.getLong(1) && archived == "archive".equals(intent);
                    if (revision == r.getLong(1) && phase.equals(r.getString(2)) && archived == r.getBoolean(5) && java.util.Objects.equals(decision, r.getString(3))) { c.rollback(); return; }
                    alert = (!phase.equals(r.getString(2)) && phase.contains("fail")) || (decision != null && !decision.equals(r.getString(3)));
                    try (PreparedStatement u = c.prepareStatement("UPDATE hvmig_job SET phase=?,pending_decision=?,revision=?,archived=?,pending_record_op=?,updated=NOW() WHERE id=?")) {
                        u.setString(1, phase); u.setString(2, decision); u.setLong(3, revision); u.setBoolean(4, archived); u.setString(5, resolved ? null : intent); u.setLong(6, route.id); u.executeUpdate();
                    }
                    event(c, route.id, "engine_readback", "Phase: " + phase + (decision == null ? "" : "; decision: " + decision) + (archived ? "; archived" : ""), "engine");
                }
                c.commit();
            } catch (Exception e) { c.rollback(); throw e; }
        }
        if (alert) { alerts.sendAlert(ALERT, route.zone, null, "Hyper-V migration requires attention", "Review migration job " + route.uuid); }
    }
}
