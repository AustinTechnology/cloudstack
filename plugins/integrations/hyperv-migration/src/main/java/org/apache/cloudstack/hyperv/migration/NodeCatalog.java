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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.cloud.utils.component.PluggableService;
import com.cloud.utils.db.TransactionLegacy;

public class NodeCatalog implements PluggableService {
    @Override
    public List<Class<?>> getCommands() {
        return List.of(AddHyperVMigrationNodeAccessCmd.class, UpdateHyperVMigrationNodeAccessCmd.class, DeleteHyperVMigrationNodeAccessCmd.class,
                ListHyperVMigrationNodeAccessCmd.class, TestHyperVMigrationNodeAccessCmd.class);
    }

    static String id(String value) {
        if (value == null || !UUID.fromString(value).toString().equals(value)) { throw new IllegalArgumentException("Invalid resource UUID"); }
        return value;
    }

    static String publicKey(String key) {
        if (key == null || key.length() > 8192 || !key.matches("(ssh-ed25519|ecdsa-sha2-nistp256|ssh-rsa) [A-Za-z0-9+/]+=*")) {
            throw new IllegalArgumentException("Enter a public key without options or a comment");
        }
        String[] fields = key.split(" ");
        ByteBuffer blob = ByteBuffer.wrap(Base64.getDecoder().decode(fields[1]));
        byte[] algorithm = fields[0].getBytes(StandardCharsets.US_ASCII);
        if (blob.remaining() <= 4 + algorithm.length || blob.getInt() != algorithm.length) { throw new IllegalArgumentException("Invalid public key"); }
        for (byte b : algorithm) { if (blob.get() != b) { throw new IllegalArgumentException("Invalid key algorithm"); } }
        return key;
    }

    static Map<String, String> pins(String lines) {
        if (lines == null || lines.length() > 262144) { throw new IllegalArgumentException("Node pins are required"); }
        Map<String, String> out = new TreeMap<>();
        for (String line : lines.split("\n", -1)) {
            String[] pair = line.split("=", 2);
            if (pair.length != 2 || out.put(id(pair[0]), publicKey(pair[1])) != null) { throw new IllegalArgumentException("Invalid or duplicate node pin"); }
        }
        return out;
    }

    static String host(Connection conn, String cluster, String host) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE((SELECT d.value FROM host_details d WHERE d.host_id=h.id AND d.name='External:url'),h.private_ip_address) FROM host h JOIN cluster c ON c.id=h.cluster_id WHERE h.uuid=? AND c.uuid=? AND h.removed IS NULL AND c.removed IS NULL AND h.type='Routing' AND c.hypervisor_type='External'")) {
            ps.setString(1, host); ps.setString(2, cluster);
            // An External host's private_ip_address is the literal "External"; its node address is the External:url host detail.
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) { String a = rs.getString(1); if (a != null && a.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}")) { return a; } } }
        }
        throw new IllegalArgumentException("Host not in this external target cluster");
    }

    static String ips(String addresses) {
        if (addresses == null || addresses.length() > 1024) { throw new IllegalArgumentException("Management IPv4 addresses required"); }
        for (String addr : addresses.split(",", -1)) {
            String[] parts = addr.split("\\.", -1);
            if (parts.length != 4) { throw new IllegalArgumentException("Invalid management IPv4 address"); }
            for (String part : parts) { if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255) { throw new IllegalArgumentException("Invalid management IPv4 address"); } }
        }
        return addresses;
    }

    public NodeResponse save(boolean add, String uuid, String cluster, String user, String sha, String publicKey, String pins, String addresses) {
        SourceCatalog.requireAdmin();
        String record = add ? UUID.randomUUID().toString() : id(uuid);
        id(cluster); publicKey(publicKey); ips(addresses);
        if (user == null || !user.matches("[a-z_][a-z0-9_-]{0,30}") || sha == null || !sha.matches("[0-9a-f]{64}")) { throw new IllegalArgumentException("Invalid SSH user or engine digest"); }
        Map<String, String> keys = pins(pins);
        String fields = "ssh_user=?,engine_sha256=?,public_key=?,pinned_host_keys=?,management_ips=?,name=?,credential_ref=?";
        String sql = add ? "INSERT INTO hvmig_node_access SET " + fields + ",uuid=?,cluster_uuid=?,created=NOW()" : "UPDATE hvmig_node_access SET " + fields
                + " WHERE uuid=? AND cluster_uuid=? AND removed IS NULL";
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (String host : keys.keySet()) { host(conn, cluster, host); }
                if (!add) { guardUpdate(conn, record, cluster, user, sha, publicKey, pins, addresses); }
                ps.setString(1, user); ps.setString(2, sha); ps.setString(3, publicKey); ps.setString(4, pins); ps.setString(5, addresses);
                ps.setString(6, cluster); ps.setString(7, cluster); ps.setString(8, record); ps.setString(9, cluster);
                if (ps.executeUpdate() != 1) { throw new IllegalArgumentException("Node access missing"); }
                conn.commit();
            } catch (RuntimeException e) { conn.rollback(); throw e; }
        } catch (SQLException e) { throw new IllegalStateException("Cannot save node access"); }
        return list(record).get(0);
    }

    /** Locks the node row and its jobs (so no job can start or change meanwhile), then applies {@link NodeUpdateGuard}. */
    static void guardUpdate(Connection conn, String record, String cluster, String user, String sha, String publicKey, String pins, String addresses) throws SQLException {
        long nodeId; boolean digest, access;
        try (PreparedStatement ps = conn.prepareStatement("SELECT id,ssh_user,engine_sha256,public_key,pinned_host_keys,management_ips FROM hvmig_node_access WHERE uuid=? AND cluster_uuid=? AND removed IS NULL FOR UPDATE")) {
            ps.setString(1, record); ps.setString(2, cluster);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) { throw new IllegalArgumentException("Node access missing"); }
                nodeId = rs.getLong(1);
                digest = !sha.equals(rs.getString(3));
                access = !user.equals(rs.getString(2)) || !publicKey.equals(rs.getString(4)) || !pins.equals(rs.getString(5)) || !addresses.equals(rs.getString(6));
            }
        }
        List<NodeUpdateGuard.Job> jobs = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT uuid,phase,pending_decision,worker_status,record_state,pending_record_op,requires_hold,archived FROM hvmig_job WHERE node_id=? ORDER BY id FOR UPDATE")) {
            ps.setLong(1, nodeId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) { jobs.add(new NodeUpdateGuard.Job(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getBoolean(7), rs.getBoolean(8))); }
            }
        }
        String blocked = NodeUpdateGuard.blocker(jobs, digest, access);
        if (blocked != null) { throw new IllegalArgumentException(blocked); }
    }

    public List<NodeResponse> list(String id) {
        SourceCatalog.requireAdmin();
        List<NodeResponse> result = new ArrayList<>();
        String sql = "SELECT n.uuid,n.cluster_uuid,c.name,n.ssh_user,n.engine_sha256,n.public_key,n.pinned_host_keys,n.management_ips FROM hvmig_node_access n JOIN cluster c ON n.cluster_uuid=c.uuid WHERE n.removed IS NULL AND c.removed IS NULL";
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException(); PreparedStatement ps = conn.prepareStatement(sql + (id == null ? "" : " AND n.uuid=?") + " ORDER BY c.name")) {
            if (id != null) { ps.setString(1, id(id)); }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    NodeResponse n = new NodeResponse(); n.id = rs.getString(1); n.clusterUuid = rs.getString(2); n.name = rs.getString(3);
                    n.sshUser = rs.getString(4); n.engineSha256 = rs.getString(5); n.publicKey = publicKey(rs.getString(6)); n.pinnedHostnames = List.copyOf(pins(rs.getString(7)).keySet());
                    n.authorizedKeysLine = "restrict,command=\"" + PinnedMigrationTransport.COMMAND + "\",from=\"" + ips(rs.getString(8)) + "\" " + n.publicKey;
                    n.readiness = "Not tested"; result.add(n);
                }
            }
            Map<String, String> hostNames = NameResolver.resolve(conn, result.stream().flatMap(n -> n.pinnedHostnames.stream()).collect(java.util.stream.Collectors.toList()));
            for (NodeResponse n : result) {
                n.pinnedHosts = new ArrayList<>();
                for (String h : n.pinnedHostnames) { n.pinnedHosts.add(Map.of("id", h, "name", hostNames.getOrDefault(h, h))); }
            }
        } catch (SQLException e) { throw new IllegalStateException("Cannot list node access"); }
        return result;
    }

    MigrationNodeTransport.NodeTarget target(String access, String hostId) {
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException(); PreparedStatement ps = conn.prepareStatement("SELECT cluster_uuid,ssh_user,engine_sha256,pinned_host_keys FROM hvmig_node_access WHERE uuid=? AND removed IS NULL")) {
            ps.setString(1, id(access));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Map<String, String> keys = pins(rs.getString(4));
                    if (!keys.containsKey(id(hostId))) { throw new IllegalArgumentException("Host not pinned"); }
                    return new MigrationNodeTransport.NodeTarget(host(conn, rs.getString(1), hostId), 22, rs.getString(2), rs.getString(1), keys.get(hostId), rs.getString(3), PinnedMigrationTransport.COMMAND);
                }
            }
        } catch (SQLException e) { throw new IllegalStateException("Cannot resolve node access"); }
        throw new IllegalArgumentException("Node access missing");
    }

    public NodeResponse test(String access) {
        SourceCatalog.requireAdmin();
        NodeResponse n = list(id(access)).stream().findFirst().orElseThrow();
        try (var resolver = VaultSettings.open()) {
            for (String host : n.pinnedHostnames) {
                var target = target(access, host);
                Map<?, ?> caps = (Map<?, ?>) new PinnedMigrationTransport().request(target, Map.of("version", 1, "op", "capabilities"), new MigrationCredentialVault(resolver)).get("result");
                if (!n.engineSha256.equals(caps.get("artifact_sha256")) || !Integer.valueOf(1).equals(caps.get("protocol_version")) || !"/var/lib/hvmigrate".equals(caps.get("state_dir"))) {
                    throw new IllegalArgumentException();
                }
            }
            n.tested = true; n.readiness = "Ready"; return n;
        } catch (Exception e) { throw new IllegalStateException("Access test failed; check host pins, vault and installed engine digest"); }
    }

    public void remove(String access) {
        SourceCatalog.requireAdmin();
        try (Connection conn = TransactionLegacy.getStandaloneConnectionWithException(); PreparedStatement ps = conn.prepareStatement("UPDATE hvmig_node_access SET removed=NOW() WHERE uuid=? AND removed IS NULL AND NOT EXISTS (SELECT 1 FROM hvmig_job WHERE node_id=hvmig_node_access.id)")) {
            ps.setString(1, id(access)); if (ps.executeUpdate() != 1) { throw new IllegalArgumentException("Node access missing or in use"); }
        } catch (SQLException e) { throw new IllegalStateException("Cannot remove node access"); }
    }
}
