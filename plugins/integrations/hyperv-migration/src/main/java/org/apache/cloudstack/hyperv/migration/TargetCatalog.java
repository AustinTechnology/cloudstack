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
import javax.inject.Inject;
import com.cloud.utils.component.PluggableService;
import org.apache.cloudstack.hyperv.migration.HyperVMigrationService.StorageTier;

public class TargetCatalog implements PluggableService {
    @Inject private NodeCatalog nodes;
    @Override public List<Class<?>> getCommands() { return List.of(ListHyperVMigrationTargetsCmd.class); }

    public TargetResponse discover(String access, String host) {
        SourceCatalog.requireAdmin();
        var target = nodes.target(access, host);
        try (var resolver = VaultSettings.open(); Connection c = JobCatalog.db()) {
            var transport = new PinnedMigrationTransport(); var vault = new MigrationCredentialVault(resolver);
            var caps = (Map<?, ?>) transport.request(target, Map.of("version", 1, "op", "capabilities"), vault).get("result");
            if (!target.engineSha256().equals(caps.get("artifact_sha256"))) { throw new IllegalStateException(); }
            var data = (Map<?, ?>) transport.request(target, Map.of("version", 1, "op", "targets"), vault).get("result");
            TargetResponse out = new TargetResponse(); out.hostid = host; out.hostname = NameResolver.resolve(c, List.of(host)).get(host); out.node = label(data.get("node"));
            out.recommendedVmid = (Integer) data.get("recommended_vmid"); out.bridges = new ArrayList<>(); out.temporaryStorage = new ArrayList<>(); out.storages = new ArrayList<>();
            for (Object item : (List<?>) data.get("bridges")) { var bridge = (Map<?, ?>) item; if (enabled(bridge.get("active"))) { out.bridges.add(label(bridge.get("name"))); } }
            for (Object item : (List<?>) data.get("storages")) {
                var storage = (Map<?, ?>) item;
                if (!(storage.get("content") instanceof List) || !((List<?>) storage.get("content")).contains("images") || !enabled(storage.get("active"))) { continue; }
                String id = label(storage.get("id"));
                if (enabled(storage.get("supports_qcow2"))) { out.temporaryStorage.add(id); }
                if (enabled(storage.get("supports_raw")) && storage.get("available") instanceof Number) {
                    Map<String, Object> pool = pool(c, access, host, id, ((Number) storage.get("available")).longValue());
                    if (pool != null) { out.storages.add(pool); }
                }
            }
            return out;
        } catch (Exception e) { throw new IllegalStateException("Cannot verify target storage and networks"); }
    }

    static boolean enabled(Object value) { return Boolean.TRUE.equals(value) || Integer.valueOf(1).equals(value); }
    static String label(Object value) {
        if (!(value instanceof String) || !((String) value).matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}")) { throw new IllegalArgumentException("Invalid provider identifier"); }
        return (String) value;
    }

    private Map<String, Object> pool(Connection c, String access, String host, String storage, long providerFree) throws SQLException {
        String sql = "SELECT p.id,p.uuid,p.capacity_bytes,p.used_bytes,p.name FROM hvmig_pool_binding b JOIN storage_pool p ON p.uuid=b.pool_uuid "
                + "JOIN host h ON h.data_center_id=p.data_center_id JOIN cluster cl ON cl.id=h.cluster_id AND (p.cluster_id IS NULL OR p.cluster_id=cl.id) "
                // External pools are zone scope (cluster_id is NULL); the cluster comes from the target host, reached through its host reference.
                + "JOIN hvmig_node_access n ON n.cluster_uuid=cl.uuid AND n.uuid=b.node_access_uuid JOIN storage_pool_host_ref ph ON ph.host_id=h.id AND ph.pool_id=p.id "
                + "WHERE b.node_access_uuid=? AND h.uuid=? AND BINARY b.storage_id=BINARY ? AND p.removed IS NULL AND p.status='Up' AND n.removed IS NULL AND h.removed IS NULL AND h.status='Up' AND h.resource_state='Enabled' AND cl.removed IS NULL AND cl.allocation_state='Enabled' AND NOT EXISTS (SELECT 1 FROM storage_pool_and_access_group_map g WHERE g.pool_id=p.id)";
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, access); p.setString(2, host); p.setString(3, storage);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next() || r.getObject(3) == null || r.getObject(4) == null || providerFree <= 0) { return null; }
                long capacity = r.getLong(3), used = r.getLong(4); if (used < 0 || capacity <= used) { return null; }
                StorageTier tier;
                try { tier = poolTier(c, r.getLong(1)); } catch (IllegalArgumentException e) { return null; }
                return Map.of("uuid", r.getString(2), "name", String.valueOf(r.getString(5)), "storageId", storage, "tier", tier.name(), "offerings", offerings(c, r.getLong(1), tier), "freeBytes", Math.min(providerFree, capacity - used));
            }
        }
    }

    // Resolve native offering tag tokens against exact pool tag rows. Names are never tier labels.
    // Rule-based tags, encryption, non-public or scoped offerings need a separate policy check.
    static List<Map<String,Object>> offerings(Connection c, long pool, StorageTier tier) throws SQLException {
        Map<String,Long> ids = new HashMap<>(); Map<Long,StorageTier> tiers = new HashMap<>();
        try (var q=c.prepareStatement("SELECT t.id,t.tag,t.is_tag_a_rule,m.tier FROM storage_pool_tags t LEFT JOIN hvmig_tier_catalog m ON m.tag_id=t.id WHERE t.pool_id=?")) {
            q.setLong(1,pool); try (var r=q.executeQuery()) { while (r.next()) {
                if (r.getBoolean(3) || ids.put(r.getString(2),r.getLong(1))!=null) { return List.of(); }
                if (r.getString(4)!=null) { tiers.put(r.getLong(1),StorageTier.valueOf(r.getString(4))); }
            } }
        }
        List<Map<String,Object>> result=new ArrayList<>();
        String sql="SELECT o.uuid,o.tags,o.disk_size,o.customized,o.name FROM disk_offering o WHERE o.removed IS NULL AND o.state='Active' AND o.display_offering=1 AND o.encrypt=0 AND o.compute_only=0 AND o.use_local_storage=0 AND o.tags IS NOT NULL AND NOT EXISTS (SELECT 1 FROM disk_offering_details d WHERE d.offering_id=o.id)";
        try (var q=c.prepareStatement(sql); var r=q.executeQuery()) { while(r.next()) {
            List<Long> tags=new ArrayList<>(); for(String tag:r.getString(2).split(",",-1)) { tags.add(ids.get(tag.trim())); }
            if (tags.contains(null)) { continue; }
            try { if(StorageTierMatcher.tier(tags,tiers)!=tier) { continue; } } catch(IllegalArgumentException e) { continue; }
            result.add(Map.of("uuid",r.getString(1),"name",String.valueOf(r.getString(5)),"custom",r.getBoolean(4),"bytes",r.getLong(3)));
        } }
        return result;
    }

    static StorageTier sourceTier(Connection c, long pool, String offeringTags) throws SQLException {
        StorageTier expected=poolTier(c,pool);
        if (offeringTags==null || offeringTags.isBlank()) { throw new IllegalArgumentException("The disk offering has no storage tag"); }
        Map<Long,StorageTier> mapped=new HashMap<>();
        try(var q=c.prepareStatement("SELECT t.id,m.tier FROM storage_pool_tags t LEFT JOIN hvmig_tier_catalog m ON m.tag_id=t.id WHERE t.pool_id=? AND BINARY t.tag=BINARY ? AND t.is_tag_a_rule=0")) {
            for(String tag:offeringTags.split(",",-1)) {
                q.setLong(1,pool); q.setString(2,tag.trim()); try(var r=q.executeQuery()) {
                    if(!r.next()) { throw new IllegalArgumentException("The disk offering's storage tag is not a tag of the pool"); }
                    if(r.getString(2)!=null) { mapped.put(r.getLong(1),StorageTier.valueOf(r.getString(2))); }
                    if(r.next()) { throw new IllegalArgumentException("The disk offering's storage tag is ambiguous in the pool"); }
                }
            }
        }
        if(StorageTierMatcher.tier(mapped.keySet(),mapped)!=expected) { throw new IllegalArgumentException("The disk offering's tier differs from the pool's tier"); }
        return expected;
    }

    static StorageTier poolTier(Connection c, long pool) throws SQLException {
        Map<Long, StorageTier> catalog = new HashMap<>();
        try (PreparedStatement p = c.prepareStatement("SELECT t.id,m.tier FROM storage_pool_tags t JOIN hvmig_tier_catalog m ON m.tag_id=t.id WHERE t.pool_id=? AND t.is_tag_a_rule=0")) {
            p.setLong(1, pool);
            try (ResultSet r = p.executeQuery()) { while (r.next()) { catalog.put(r.getLong(1), StorageTier.valueOf(r.getString(2))); } }
        }
        return StorageTierMatcher.tier(catalog.keySet(), catalog);
    }
}
