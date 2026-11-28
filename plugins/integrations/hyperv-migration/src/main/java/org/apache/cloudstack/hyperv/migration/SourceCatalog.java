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
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.apache.cloudstack.context.CallContext;
import com.cloud.user.Account;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.db.TransactionLegacy;

public class SourceCatalog implements PluggableService {
    @Override
    public List<Class<?>> getCommands() {
        return List.of(AddHyperVMigrationSourcesCmd.class, UpdateHyperVMigrationSourcesCmd.class, DeleteHyperVMigrationSourcesCmd.class, ListHyperVMigrationSourcesCmd.class);
    }

    static void requireAdmin() {
        if (CallContext.current().getCallingAccount().getType() != Account.Type.ADMIN) {
            throw new SecurityException("Root administrator required");
        }
    }

    public List<SourceResponse> list() {
        requireAdmin();
        List<SourceResponse> rows = new ArrayList<>();
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException(); PreparedStatement ps = conn.prepareStatement(
                "SELECT uuid,name,seed_hosts,transport,trust_profile,credential_ref,cluster_uuid FROM hvmig_source WHERE removed IS NULL ORDER BY name"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                TrustedSourceBinding.SourceRecord row = new TrustedSourceBinding.SourceRecord(rs.getString(1), rs.getString(2), List.of(rs.getString(3).split(",", -1)),
                        TrustedSourceBinding.Transport.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6), false);
                TrustedSourceBinding.validateRecord(row);
                SourceResponse response = new SourceResponse(row); response.clusterUuid = rs.getString(7); rows.add(response);
            }
            return rows;
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read migration sources");
        }
    }

    public SourceResponse save(boolean create, String id, String name, List<String> hosts, String transport, String profile, String clusterId) {
        requireAdmin();
        String uuid = create ? UUID.randomUUID().toString() : id;
        String reference = TrustedSourceBinding.expectedCredentialReference(uuid);
        if (hosts == null || hosts.size() > 32 || name == null || !name.matches("[A-Za-z0-9][A-Za-z0-9 ._-]{0,127}") || transport == null) {
            throw new IllegalArgumentException("Check the source name, hosts and transport");
        }
        TrustedSourceBinding.Transport auth;
        try { auth = TrustedSourceBinding.Transport.valueOf(transport.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Unsupported WinRM authentication"); }
        TrustedSourceBinding.SourceRecord row = new TrustedSourceBinding.SourceRecord(uuid, name, hosts, auth, profile, reference, false);
        TrustedSourceBinding.validateRecord(row);
        if (clusterId != null) { NodeCatalog.id(clusterId); }
        String columns = "name=?,seed_hosts=?,transport=?,trust_profile=?,credential_ref=?,cluster_name=?,cluster_uuid=?";
        String sql = create ? "INSERT INTO hvmig_source SET " + columns + ",uuid=?,created=NOW()" : "UPDATE hvmig_source SET " + columns
                + " WHERE uuid=? AND removed IS NULL AND NOT EXISTS (SELECT 1 FROM hvmig_job WHERE source_id=hvmig_source.id)";
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name); ps.setString(2, String.join(",", hosts)); ps.setString(3, auth.name()); ps.setString(4, profile);
            ps.setString(5, reference); ps.setString(6, name); ps.setString(7, clusterId); ps.setString(8, uuid);
            if (clusterId != null) {
                try (PreparedStatement cp = conn.prepareStatement("SELECT id FROM cluster WHERE uuid=? AND removed IS NULL AND hypervisor_type='External'")) {
                    cp.setString(1, clusterId);
                    try (ResultSet rows = cp.executeQuery()) { if (!rows.next()) { throw new IllegalArgumentException("External source cluster not found"); } }
                }
            }
            if (ps.executeUpdate() != 1) { throw new IllegalStateException("Source missing or referenced by a job"); }
            SourceResponse response = new SourceResponse(row); response.clusterUuid = clusterId; return response;
        } catch (SQLException e) { throw new IllegalStateException("Cannot save migration source"); }
    }

    public void remove(String id) {
        requireAdmin();
        TrustedSourceBinding.expectedCredentialReference(id);
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException(); PreparedStatement ps = conn.prepareStatement(
                "UPDATE hvmig_source SET removed=NOW() WHERE uuid=? AND removed IS NULL AND NOT EXISTS (SELECT 1 FROM hvmig_job WHERE source_id=hvmig_source.id)")) {
            ps.setString(1, id);
            if (ps.executeUpdate() != 1) { throw new IllegalStateException("Source missing or referenced by a job"); }
        } catch (SQLException e) { throw new IllegalStateException("Cannot remove migration source"); }
    }
}
