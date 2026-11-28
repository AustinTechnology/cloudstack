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

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import com.cloud.exception.CloudRuntimeException;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.db.Transaction;
import com.cloud.utils.db.TransactionCallback;
import com.cloud.utils.db.TransactionLegacy;
import com.cloud.vm.MigrationHoldService;

/** Persistent per-VM hold service. Its table is appended to the External adoption schema. */
public class ExternalMigrationHoldService extends ManagerBase implements MigrationHoldService {

    @Override
    public boolean isHeld(long vmId) {
        return transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM external_vm_migration_holds WHERE vm_id=?")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) { return r.next(); }
            }
        });
    }

    @Override
    public Hold get(long vmId) {
        return transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT vm_uuid,job_uuid,original_ha,phase FROM external_vm_migration_holds WHERE vm_id=?")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? new Hold(vmId, r.getString(1), r.getString(2), r.getBoolean(3), r.getString(4)) : null;
                }
            }
        });
    }

    @Override
    public Hold acquire(long vmId, String vmUuid, String jobUuid, boolean originalHaEnabled) {
        canonicalUuid(vmUuid);
        canonicalUuid(jobUuid);
        GlobalLock lock = GlobalLock.getInternLock("external.instance." + vmId);
        boolean locked = false;
        try {
            locked = lock.lock(1);
            if (!locked) throw new CloudRuntimeException("Migration hold rejected: External VM operation is active");
            try {
                return transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("SELECT uuid,ha_enabled FROM vm_instance WHERE id=? AND removed IS NULL FOR UPDATE")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || !vmUuid.equals(r.getString(1))) throw new CloudRuntimeException("Migration hold rejected: VM identity changed");
                    actualHa = r.getBoolean(2);
                }
            }
            if (actualHa != originalHaEnabled) throw new CloudRuntimeException("Migration hold rejected: HA state changed during preparation");
            // Do not take ownership of an in-flight or queued CloudStack operation.
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM vm_work_job WHERE vm_instance_id=? LIMIT 1")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) { if (r.next()) throw new CloudRuntimeException("Migration hold rejected: VM operation is queued or in progress"); }
            }
            try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM op_it_work WHERE instance_id=? AND step<>'Done' LIMIT 1")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) { if (r.next()) throw new CloudRuntimeException("Migration hold rejected: VM operation is in progress"); }
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO external_vm_migration_holds (vm_id,vm_uuid,job_uuid,original_ha,phase,created_at,updated_at) VALUES (?,?,?,?,'held',SYSDATE(6),SYSDATE(6))")) {
                s.setLong(1, vmId); s.setString(2, vmUuid); s.setString(3, jobUuid); s.setBoolean(4, originalHaEnabled); s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement("UPDATE vm_instance SET ha_enabled=0 WHERE id=? AND uuid=?")) {
                s.setLong(1, vmId); s.setString(2, vmUuid); s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement("SELECT ha_enabled FROM vm_instance WHERE id=? AND uuid=?")) {
                s.setLong(1, vmId); s.setString(2, vmUuid);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || r.getBoolean(1)) throw new CloudRuntimeException("Migration hold rejected: HA disable readback failed");
                }
            }
            return new Hold(vmId, vmUuid, jobUuid, originalHaEnabled, "held");
                });
            } finally {
                if (locked) lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    @Override
    public void release(long vmId, String vmUuid, String jobUuid) {
        canonicalUuid(vmUuid);
        canonicalUuid(jobUuid);
        transaction(c -> {
            boolean originalHa;
            try (PreparedStatement s = c.prepareStatement("SELECT original_ha FROM external_vm_migration_holds WHERE vm_id=? AND BINARY vm_uuid=BINARY ? AND BINARY job_uuid=BINARY ? FOR UPDATE")) {
                s.setLong(1, vmId); s.setString(2, vmUuid); s.setString(3, jobUuid);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) throw new CloudRuntimeException("Migration hold release rejected: owner or VM identity mismatch");
                    originalHa = r.getBoolean(1);
                }
            }
            try (PreparedStatement s = c.prepareStatement("SELECT ha_enabled,uuid FROM vm_instance WHERE id=? FOR UPDATE")) {
                s.setLong(1, vmId);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || !vmUuid.equals(r.getString(2)) || r.getBoolean(1)) {
                        throw new CloudRuntimeException("Migration hold release rejected: VM identity or held HA state changed");
                    }
                }
            }
            try (PreparedStatement s = c.prepareStatement("UPDATE vm_instance SET ha_enabled=? WHERE id=? AND uuid=? AND ha_enabled=0")) {
                s.setBoolean(1, originalHa); s.setLong(2, vmId); s.setString(3, vmUuid);
                s.executeUpdate();
            }
            try (PreparedStatement s = c.prepareStatement("DELETE FROM external_vm_migration_holds WHERE vm_id=? AND BINARY vm_uuid=BINARY ? AND BINARY job_uuid=BINARY ?")) {
                s.setLong(1, vmId); s.setString(2, vmUuid); s.setString(3, jobUuid);
                if (s.executeUpdate() != 1) throw new CloudRuntimeException("Migration hold release rejected: owner changed");
            }
            return null;
        });
    }

    private static void canonicalUuid(String value) {
        if (value == null || !UUID.fromString(value).toString().equals(value)) throw new IllegalArgumentException("canonical UUID required");
    }

    @FunctionalInterface private interface SqlWork<T> { T run(java.sql.Connection connection) throws SQLException; }

    private static <T> T transaction(SqlWork<T> work) {
        return Transaction.execute((TransactionCallback<T>) status -> {
            try {
                return work.run(TransactionLegacy.currentTxn().getConnection());
            } catch (SQLException e) {
                throw new CloudRuntimeException("Migration hold database operation failed", e);
            }
        });
    }
}
