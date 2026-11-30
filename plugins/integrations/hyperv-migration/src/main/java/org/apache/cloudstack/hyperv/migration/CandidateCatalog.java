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

    public List<CandidateResponse> inventory(String sourceId, String nodeId, String hostId) {
        SourceCatalog.requireAdmin();
        try {
            Source saved = source(sourceId);
            var args = new TrustedSourceBinding().inventoryArgs(new TrustedSourceBinding.InventorySelection(sourceId), id -> saved.record);
            var target = nodes.target(nodeId, hostId);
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
                        MigrationCredentialVault.requireNoEcho(data,secret);
                        if (!sourceId.equals(data.get("source_id"))) { throw new IllegalStateException(); }
                        boolean partial = !"complete".equals(data.get("status"));
                        List<?> vms = (List<?>) data.get("vms");
                        if (partial && vms.isEmpty()) { throw new IllegalStateException(); }
                        try (Connection c = JobCatalog.db()) {
                            for (Object vm : vms) { rows.add(join(c, saved, (Map<?, ?>) vm, partial)); }
                        }
                    });
                }
                return rows;
            }
        } catch (Exception e) {
            // Operator diagnostics only: exception type and throw site, never the message (it may carry provider text).
            StackTraceElement[] frames = e.getStackTrace(); String at = frames.length == 0 ? "" : frames[0] + (frames.length > 1 ? " <- " + frames[1] : "");
            org.apache.logging.log4j.LogManager.getLogger(CandidateCatalog.class).warn("Hyper-V migration inventory unavailable: {} at {}", e.getClass().getSimpleName(), at);
            throw new IllegalStateException("Inventory unavailable. Check the saved source, node, engine and vault configuration."); }
    }

    private CandidateResponse join(Connection c, Source saved, Map<?, ?> vm, boolean partial) throws SQLException {
        CandidateResponse row = new CandidateResponse(); row.sourceGuid = NodeCatalog.id((String) vm.get("id"));
        String name = (String) vm.get("name"); row.name = name != null && name.matches("[A-Za-z0-9 ._-]{1,128}") ? name : "Unnamed VM";
        row.blockers = new ArrayList<>();
        if (partial) { row.blockers.add("Inventory is incomplete. Check all enrolled source hosts."); }
        if (!Boolean.TRUE.equals(vm.get("eligible"))) { row.blockers.add("The source engine did not confirm eligibility."); }
        matchCloudStack(c, saved.cluster, row, name);
        try { CandidateDetails.join(c, saved.record.uuid(), row, vm.get("detail")); }
        catch (CandidateDetails.NonL2NetworkException e) { row.blockers.add("A network of this VM in CloudStack is not an L2 network. Only guests on L2 networks can be migrated in this version."); }
        catch (IllegalArgumentException e) { row.blockers.add("The inventory or CloudStack record has a missing or conflicting identity."); }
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
