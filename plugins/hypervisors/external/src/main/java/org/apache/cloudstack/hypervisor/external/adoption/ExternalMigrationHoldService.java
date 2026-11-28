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
package org.apache.cloudstack.hypervisor.external.adoption;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.db.GlobalLock;
import com.cloud.utils.db.Transaction;
import com.cloud.utils.db.TransactionCallback;
import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.vm.MigrationHoldService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Persistent per-VM migration hold. The table is owned by this plugin and created idempotently at start.
 * A hold has no lease and no expiry; see {@link MigrationHoldService}.
 */
public class ExternalMigrationHoldService extends ManagerBase implements MigrationHoldService {
    static final String SCHEMA = "/org/apache/cloudstack/hypervisor/external/adoption/migration-hold-schema.sql";
    /** Provider identity of a VM record: what a rollback must find unchanged. Each also exists with an External: and external. prefix. */
    static final String[] IDENTITY_KEYS = {"proxmox_vmid", "proxmox_cluster", "adopt_existing", "adopt_claim_id",
            "adopt_claim_generation", "adopt_manifest_sha256", "adopt_manifest_json"};

    @FunctionalInterface
    interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    @Override
    public boolean start() {
        applySchema();
        return true;
    }

    /** Idempotent: every statement is CREATE TABLE IF NOT EXISTS. */
    void applySchema() {
        final String sql;
        try (InputStream in = ExternalMigrationHoldService.class.getResourceAsStream(SCHEMA)) {
            if (in == null) {
                throw new CloudRuntimeException("Cannot read " + SCHEMA);
            }
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CloudRuntimeException("Cannot read " + SCHEMA, e);
        }
        StringBuilder clean = new StringBuilder();
        for (String line : sql.split("\n")) {
            if (!line.trim().startsWith("--")) {
                clean.append(line).append('\n');
            }
        }
        tx(c -> {
            for (String statement : clean.toString().split(";")) {
                if (!statement.trim().isEmpty()) {
                    try (Statement s = c.createStatement()) {
                        s.execute(statement);
                    }
                }
            }
            return null;
        });
    }

    /** One database transaction. Overridden by tests, which run the same SQL on a plain JDBC connection. */
    <T> T tx(SqlWork<T> work) {
        return Transaction.execute((TransactionCallback<T>) status -> {
            try {
                return work.run(TransactionLegacy.currentTxn().getConnection());
            } catch (SQLException e) {
                throw new CloudRuntimeException("Migration hold database operation failed", e);
            }
        });
    }

    /** True when an External disk change or refresh of the VM is running right now. */
    boolean instanceLockBusy(long vmId) {
        GlobalLock lock = GlobalLock.getInternLock("external.instance." + vmId);
        try {
            if (!lock.lock(1)) {
                return true;
            }
            lock.unlock();
            return false;
        } finally {
            lock.releaseRef();
        }
    }

    @Override
    public boolean isHeld(long vmId) {
        return tx(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM external_vm_migration_holds WHERE vm_id=?")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) {
                    return r.next();
                }
            }
        });
    }

    @Override
    public java.util.Set<Long> heldAmong(java.util.Collection<Long> vmIds) {
        java.util.Set<Long> held = new java.util.HashSet<>();
        if (vmIds == null || vmIds.isEmpty()) {
            return held;
        }
        java.util.List<Long> ids = new java.util.ArrayList<>(vmIds);
        for (int from = 0; from < ids.size(); from += 500) {
            java.util.List<Long> chunk = ids.subList(from, Math.min(ids.size(), from + 500));
            StringBuilder marks = new StringBuilder();
            for (int i = 0; i < chunk.size(); i++) {
                marks.append(i == 0 ? "?" : ",?");
            }
            held.addAll(tx(c -> {
                java.util.List<Long> found = new java.util.ArrayList<>();
                try (PreparedStatement s = c.prepareStatement("SELECT vm_id FROM external_vm_migration_holds WHERE vm_id IN (" + marks + ")")) {
                    for (int i = 0; i < chunk.size(); i++) {
                        s.setLong(i + 1, chunk.get(i));
                    }
                    try (ResultSet r = s.executeQuery()) {
                        while (r.next()) {
                            found.add(r.getLong(1));
                        }
                    }
                }
                return found;
            }));
        }
        return held;
    }

    @Override
    public Hold get(long vmId) {
        return tx(c -> read(c, vmId, false));
    }

    private static Hold read(Connection c, long vmId, boolean lock) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT vm_uuid,job_uuid,original_ha,phase FROM external_vm_migration_holds WHERE vm_id=?" + (lock ? " FOR UPDATE" : ""))) {
            s.setLong(1, vmId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? new Hold(vmId, r.getString(1), r.getString(2), r.getBoolean(3), r.getString(4)) : null;
            }
        }
    }

    @Override
    public Hold acquire(long vmId, String vmUuid, String jobUuid) {
        canonicalUuid(vmUuid);
        canonicalUuid(jobUuid);
        Hold hold = tx(c -> insertOrFind(c, vmId, vmUuid, jobUuid));
        if (PHASE_DRAINING.equals(hold.phase)) {
            hold = drain(hold);
        }
        return hold;
    }

    private Hold insertOrFind(Connection c, long vmId, String vmUuid, String jobUuid) throws SQLException {
        String uuid;
        boolean ha;
        try (PreparedStatement s = c.prepareStatement("SELECT uuid,ha_enabled,hypervisor_type,type FROM vm_instance WHERE id=? AND removed IS NULL FOR UPDATE")) {
            s.setLong(1, vmId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !vmUuid.equals(r.getString(1))) {
                    throw new CloudRuntimeException("Migration hold rejected: VM identity mismatch");
                }
                if (!"External".equals(r.getString(3)) || !"User".equals(r.getString(4))) {
                    throw new CloudRuntimeException("Migration hold rejected: not an External user VM");
                }
                ha = r.getBoolean(2);
            }
        }
        Hold existing = read(c, vmId, true);
        if (existing != null) {
            if (!existing.vmUuid.equals(vmUuid) || !existing.jobUuid.equals(jobUuid)) {
                throw new CloudRuntimeException("Migration hold rejected: the VM is held by another migration job");
            }
            return existing;
        }
        try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM external_vm_migration_holds WHERE job_uuid=?")) {
            s.setString(1, jobUuid);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    throw new CloudRuntimeException("Migration hold rejected: the job already holds another VM");
                }
            }
        }
        String binding = binding(c, vmId);
        try (PreparedStatement s = c.prepareStatement("INSERT INTO external_vm_migration_holds (vm_id,vm_uuid,job_uuid,original_ha,phase,binding_json,created_at,updated_at) VALUES (?,?,?,?,?,?,SYSDATE(6),SYSDATE(6))")) {
            s.setLong(1, vmId);
            s.setString(2, vmUuid);
            s.setString(3, jobUuid);
            s.setBoolean(4, ha);
            s.setString(5, PHASE_DRAINING);
            s.setString(6, binding);
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE vm_instance SET ha_enabled=0 WHERE id=? AND uuid=?")) {
            s.setLong(1, vmId);
            s.setString(2, vmUuid);
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("SELECT ha_enabled FROM vm_instance WHERE id=? AND uuid=?")) {
            s.setLong(1, vmId);
            s.setString(2, vmUuid);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || r.getBoolean(1)) {
                    throw new CloudRuntimeException("Migration hold rejected: HA disable could not be read back");
                }
            }
        }
        return new Hold(vmId, vmUuid, jobUuid, ha, PHASE_DRAINING);
    }

    /** Moves draining to held once nothing that could write the VM is active. Otherwise stays draining. */
    private Hold drain(Hold hold) {
        if (instanceLockBusy(hold.vmId)) {
            return hold;
        }
        return tx(c -> {
            Hold locked = read(c, hold.vmId, true);
            if (locked == null || !locked.jobUuid.equals(hold.jobUuid) || !locked.vmUuid.equals(hold.vmUuid)) {
                throw new CloudRuntimeException("Migration hold lost during drain");
            }
            if (!PHASE_DRAINING.equals(locked.phase) || writerActive(c, hold.vmId, hold.vmUuid)) {
                return locked;
            }
            try (PreparedStatement s = c.prepareStatement("UPDATE external_vm_migration_holds SET phase=?,updated_at=SYSDATE(6) WHERE vm_id=? AND job_uuid=? AND phase=?")) {
                s.setString(1, PHASE_HELD);
                s.setLong(2, hold.vmId);
                s.setString(3, hold.jobUuid);
                s.setString(4, PHASE_DRAINING);
                s.executeUpdate();
            }
            return new Hold(hold.vmId, hold.vmUuid, hold.jobUuid, locked.originalHaEnabled, PHASE_HELD);
        });
    }

    private static boolean exists(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                s.setObject(i + 1, args[i]);
            }
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }

    /** Queued or in-flight API jobs, VM work jobs, orchestration steps, HA work and provider operation leases. */
    static boolean writerActive(Connection c, long vmId, String vmUuid) throws SQLException {
        return exists(c, "SELECT 1 FROM async_job WHERE job_status=0 AND removed IS NULL AND ((instance_type IN ('VirtualMachine','VmSnapshot') AND instance_id=?) "
                + "OR (instance_type IN ('Volume','Snapshot') AND instance_id IN (SELECT id FROM volumes WHERE instance_id=?))) LIMIT 1", vmId, vmId)
                || exists(c, "SELECT 1 FROM vm_work_job w JOIN async_job a ON a.id=w.id WHERE w.vm_instance_id=? AND a.job_status=0 LIMIT 1", vmId)
                || exists(c, "SELECT 1 FROM op_it_work WHERE instance_id=? AND step<>'Done' LIMIT 1", vmId)
                || exists(c, "SELECT 1 FROM op_ha_work WHERE instance_id=? AND step NOT IN ('Done','Cancelled','Error') LIMIT 1", vmId)
                || exists(c, "SELECT 1 FROM external_adoption_claims WHERE BINARY cloudstack_vm_ref=BINARY ? AND (state='operating' OR operation_lease_id IS NOT NULL) LIMIT 1", vmUuid);
    }

    /** host/pod/state and provider identity details, in a stable order. */
    static String binding(Connection c, long vmId) throws SQLException {
        Map<String, Object> doc = new TreeMap<>();
        try (PreparedStatement s = c.prepareStatement("SELECT host_id,last_host_id,pod_id,state FROM vm_instance WHERE id=?")) {
            s.setLong(1, vmId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new CloudRuntimeException("VM not found");
                }
                doc.put("host_id", r.getObject(1));
                doc.put("last_host_id", r.getObject(2));
                doc.put("pod_id", r.getObject(3));
                doc.put("state", r.getString(4));
            }
        }
        Map<String, String> details = new TreeMap<>();
        try (PreparedStatement s = c.prepareStatement("SELECT name,value FROM vm_instance_details WHERE vm_id=? ORDER BY name")) {
            s.setLong(1, vmId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    if (isIdentityDetail(r.getString(1))) {
                        details.put(r.getString(1), r.getString(2));
                    }
                }
            }
        }
        doc.put("details", details);
        try {
            return new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true).writeValueAsString(doc);
        } catch (JsonProcessingException e) {
            throw new CloudRuntimeException("binding", e);
        }
    }

    static boolean isIdentityDetail(String name) {
        for (String key : IDENTITY_KEYS) {
            if (name.equals(key) || name.equals("External:" + key) || name.equals("external." + key)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void releaseAfterRollback(long vmId, String vmUuid, String jobUuid, boolean targetStopped, boolean sourceStateVerified) {
        canonicalUuid(vmUuid);
        canonicalUuid(jobUuid);
        if (!targetStopped || !sourceStateVerified) {
            throw new CloudRuntimeException("Migration hold release rejected: rollback needs the target stopped and the original source state verified");
        }
        tx(c -> {
            String binding = lockOwned(c, vmId, vmUuid, jobUuid, null, true);
            if (!binding.equals(binding(c, vmId))) {
                throw new CloudRuntimeException("Migration hold release rejected: the VM record no longer has its pre-migration binding");
            }
            restoreHaAndDelete(c, vmId, vmUuid, jobUuid);
            return null;
        });
    }

    @Override
    public void releaseAfterRehome(long vmId, String vmUuid, String jobUuid) {
        canonicalUuid(vmUuid);
        canonicalUuid(jobUuid);
        tx(c -> {
            lockOwned(c, vmId, vmUuid, jobUuid, PHASE_REHOMED, false);
            restoreHaAndDelete(c, vmId, vmUuid, jobUuid);
            return null;
        });
    }

    /** For the rehome transaction: the hold must be this job's, fully drained (held), and the VM record must still have its binding. */
    void lockHeldForRehome(long vmId, String vmUuid, String jobUuid) {
        tx(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT phase,binding_json FROM external_vm_migration_holds WHERE vm_id=? AND BINARY vm_uuid=BINARY ? AND BINARY job_uuid=BINARY ? FOR UPDATE")) {
                s.setLong(1, vmId);
                s.setString(2, vmUuid);
                s.setString(3, jobUuid);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) {
                        throw new CloudRuntimeException("Rehome rejected: the VM is not held by this job");
                    }
                    if (!PHASE_HELD.equals(r.getString(1))) {
                        throw new CloudRuntimeException("Rehome rejected: the hold is in phase " + r.getString(1) + ", not held");
                    }
                    if (!r.getString(2).equals(binding(c, vmId))) {
                        throw new CloudRuntimeException("Rehome rejected: the VM record changed while held");
                    }
                }
            }
            return null;
        });
    }

    /** Last write of the rehome transaction. */
    void markRehomed(long vmId, String vmUuid, String jobUuid, String rehomeJson) {
        tx(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE external_vm_migration_holds SET phase=?,rehome_json=?,updated_at=SYSDATE(6) WHERE vm_id=? AND BINARY vm_uuid=BINARY ? AND BINARY job_uuid=BINARY ? AND phase=?")) {
                s.setString(1, PHASE_REHOMED);
                s.setString(2, rehomeJson);
                s.setLong(3, vmId);
                s.setString(4, vmUuid);
                s.setString(5, jobUuid);
                s.setString(6, PHASE_HELD);
                if (s.executeUpdate() != 1) {
                    throw new CloudRuntimeException("Rehome rejected: the hold changed");
                }
            }
            return null;
        });
    }

    /** The audit record written by markRehomed; null when none. */
    String rehomeJson(long vmId) {
        return tx(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT rehome_json FROM external_vm_migration_holds WHERE vm_id=?")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? r.getString(1) : null;
                }
            }
        });
    }

    /** Locks the hold of exactly this VM, UUID and job. Returns its binding. */
    static String lockOwned(Connection c, long vmId, String vmUuid, String jobUuid, String requiredPhase, boolean notRehomed) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT phase,binding_json FROM external_vm_migration_holds WHERE vm_id=? AND BINARY vm_uuid=BINARY ? AND BINARY job_uuid=BINARY ? FOR UPDATE")) {
            s.setLong(1, vmId);
            s.setString(2, vmUuid);
            s.setString(3, jobUuid);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new CloudRuntimeException("Migration hold release rejected: owner or VM identity mismatch");
                }
                String phase = r.getString(1);
                if (requiredPhase != null && !requiredPhase.equals(phase)) {
                    throw new CloudRuntimeException("Migration hold release rejected: phase is " + phase + ", not " + requiredPhase);
                }
                if (notRehomed && PHASE_REHOMED.equals(phase)) {
                    throw new CloudRuntimeException("Migration hold release rejected: the VM was rehomed; release after the rehome instead");
                }
                return r.getString(2);
            }
        }
    }

    /** The last step: restore the ORIGINAL HA flag by compare-and-set from the held value, then remove the hold. */
    private static void restoreHaAndDelete(Connection c, long vmId, String vmUuid, String jobUuid) throws SQLException {
        boolean original;
        try (PreparedStatement s = c.prepareStatement("SELECT original_ha FROM external_vm_migration_holds WHERE vm_id=? AND BINARY job_uuid=BINARY ?")) {
            s.setLong(1, vmId);
            s.setString(2, jobUuid);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw new CloudRuntimeException("Migration hold release rejected: owner changed");
                }
                original = r.getBoolean(1);
            }
        }
        try (PreparedStatement s = c.prepareStatement("SELECT ha_enabled FROM vm_instance WHERE id=? AND BINARY uuid=BINARY ? AND removed IS NULL FOR UPDATE")) {
            s.setLong(1, vmId);
            s.setString(2, vmUuid);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || r.getBoolean(1)) {
                    throw new CloudRuntimeException("Migration hold release rejected: VM identity or held HA state changed");
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE vm_instance SET ha_enabled=? WHERE id=? AND BINARY uuid=BINARY ? AND ha_enabled=0")) {
            s.setBoolean(1, original);
            s.setLong(2, vmId);
            s.setString(3, vmUuid);
            if (original && s.executeUpdate() != 1) {
                throw new CloudRuntimeException("Migration hold release rejected: HA restore lost its compare-and-set");
            }
        }
        try (PreparedStatement s = c.prepareStatement("DELETE FROM external_vm_migration_holds WHERE vm_id=? AND BINARY vm_uuid=BINARY ? AND BINARY job_uuid=BINARY ?")) {
            s.setLong(1, vmId);
            s.setString(2, vmUuid);
            s.setString(3, jobUuid);
            if (s.executeUpdate() != 1) {
                throw new CloudRuntimeException("Migration hold release rejected: owner changed");
            }
        }
    }

    @Override
    public void guardUnmanagedSource(String jobUuid, String providerCluster, String providerVmid) {
        canonicalUuid(jobUuid);
        AdoptionRegistry.canonicalCluster(providerCluster);
        if (providerVmid == null || providerVmid.isEmpty() || !providerVmid.equals(providerVmid.trim()) || providerVmid.length() > 255) {
            throw new IllegalArgumentException("exact provider VM id required");
        }
        tx(c -> {
            // Serialize with native adoption, which takes the same row lock through its claim reservation.
            try (PreparedStatement s = c.prepareStatement("SELECT job_uuid FROM external_migration_source_guards WHERE provider_cluster=? AND provider_vmid=? FOR UPDATE")) {
                s.setString(1, providerCluster);
                s.setString(2, providerVmid);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        if (jobUuid.equals(r.getString(1))) {
                            return null;
                        }
                        throw new CloudRuntimeException("Source guard rejected: another migration job guards this provider VM");
                    }
                }
            }
            if (ownerExists(c, providerCluster, providerVmid)) {
                throw new CloudRuntimeException("Source guard rejected: a CloudStack instance already owns this provider VM; migrate it as a managed VM");
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO external_migration_source_guards (provider_cluster,provider_vmid,job_uuid,created_at) VALUES (?,?,?,SYSDATE(6))")) {
                s.setString(1, providerCluster);
                s.setString(2, providerVmid);
                s.setString(3, jobUuid);
                s.executeUpdate();
            }
            return null;
        });
    }

    /** A claim row bound to a CloudStack VM, or a live instance whose provider identity details name it. */
    private static boolean ownerExists(Connection c, String cluster, String vmid) throws SQLException {
        return (vmid.matches("[1-9][0-9]{0,9}") && exists(c, "SELECT 1 FROM external_adoption_claims WHERE BINARY proxmox_cluster=BINARY ? AND proxmox_vmid=? AND state<>'released' LIMIT 1", cluster, Long.parseLong(vmid)))
                || exists(c, "SELECT 1 FROM vm_instance v JOIN vm_instance_details d ON d.vm_id=v.id JOIN vm_instance_details k ON k.vm_id=v.id "
                + "WHERE v.removed IS NULL AND v.hypervisor_type='External' AND d.name IN ('proxmox_vmid','External:proxmox_vmid','external.proxmox_vmid') AND d.value=? "
                + "AND k.name IN ('proxmox_cluster','External:proxmox_cluster','external.proxmox_cluster') AND k.value=? LIMIT 1", vmid, cluster);
    }

    @Override
    public void releaseSourceGuard(String jobUuid, String providerCluster, String providerVmid) {
        canonicalUuid(jobUuid);
        tx(c -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM external_migration_source_guards WHERE provider_cluster=? AND provider_vmid=? AND BINARY job_uuid=BINARY ?")) {
                s.setString(1, providerCluster);
                s.setString(2, providerVmid);
                s.setString(3, jobUuid);
                if (s.executeUpdate() != 1) {
                    throw new CloudRuntimeException("Source guard release rejected: no guard of this job");
                }
            }
            return null;
        });
    }

    @Override
    public boolean isSourceGuarded(String providerCluster, String providerVmid) {
        return tx(c -> exists(c, "SELECT 1 FROM external_migration_source_guards WHERE provider_cluster=? AND provider_vmid=?", providerCluster, providerVmid));
    }

    static void canonicalUuid(String value) {
        if (value == null || !UUID.fromString(value).toString().equals(value)) {
            throw new IllegalArgumentException("canonical UUID required");
        }
    }
}
