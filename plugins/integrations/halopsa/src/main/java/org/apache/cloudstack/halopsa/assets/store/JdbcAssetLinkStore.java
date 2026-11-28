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
package org.apache.cloudstack.halopsa.assets.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.commons.lang3.StringUtils;

/** JDBC implementation over the plugin-owned {@code cloud.halo_asset_link} table. */
public class JdbcAssetLinkStore implements AssetLinkStore {
    private static final int ERROR_MAX = 2000;
    private static final int NAME_MAX = 255;

    static AssetLink map(Row r) {
        AssetLink l = new AssetLink();
        l.id = r.lng("id", 0);
        l.uuid = r.str("uuid");
        l.resourceType = r.str("resource_type");
        l.resourceUuid = r.str("resource_uuid");
        l.resourceName = r.str("resource_name");
        l.mappingId = r.lng("mapping_id");
        l.clientId = r.lng("halo_client_id", 0);
        l.siteId = r.lng("halo_site_id");
        l.haloAssetId = r.lng("halo_asset_id");
        l.state = r.str("state");
        l.dirty = r.bool("dirty");
        l.dirtyReason = r.str("dirty_reason");
        l.lastHash = r.str("last_payload_hash");
        l.lastSynced = r.instant("last_synced");
        l.lastError = r.str("last_error");
        l.domainId = r.lng("domain_id", 0);
        l.accountId = r.lng("account_id", 0);
        l.created = r.instant("created");
        l.deactivated = r.instant("deactivated");
        return l;
    }

    @Override
    public List<AssetLink> all() {
        List<AssetLink> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_asset_link ORDER BY id")) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public List<AssetLink> forResource(String type, String uuid) {
        List<AssetLink> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_asset_link WHERE resource_type = ? AND resource_uuid = ? ORDER BY id", type, uuid)) {
            out.add(map(r));
        }
        return out;
    }

    @Override
    public AssetLink findByUuid(String linkUuid) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_asset_link WHERE uuid = ?", linkUuid);
        return r == null ? null : map(r);
    }

    @Override
    public AssetLink ensureLink(PlanItem p) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_asset_link WHERE resource_type = ? AND resource_uuid = ? AND halo_client_id = ?", p.resourceType, p.resourceUuid, p.clientId);
        if (r == null) {
            HaloDb.update("INSERT IGNORE INTO cloud.halo_asset_link (uuid, resource_type, resource_uuid, resource_name, mapping_id, halo_client_id, halo_site_id, state, domain_id, account_id, created) \n"
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?)", UUID.randomUUID().toString(), p.resourceType, p.resourceUuid, StringUtils.abbreviate(p.resourceName, NAME_MAX), p.mappingId,
                    p.clientId, p.siteId, AssetLink.PENDING, p.domainId, p.accountId, Instant.now());
            r = HaloDb.queryOne("SELECT * FROM cloud.halo_asset_link WHERE resource_type = ? AND resource_uuid = ? AND halo_client_id = ?", p.resourceType, p.resourceUuid, p.clientId);
        }
        return map(r);
    }

    @Override
    public void recordSynced(long linkId, Long haloAssetId, String state, String hash, Long siteId, Long mappingId, String resourceName) {
        Instant now = Instant.now();
        HaloDb.update("UPDATE cloud.halo_asset_link SET halo_asset_id = COALESCE(?, halo_asset_id), state = ?, last_payload_hash = COALESCE(?, last_payload_hash), halo_site_id = COALESCE(?, halo_site_id), \n"
                + "mapping_id = COALESCE(?, mapping_id), resource_name = COALESCE(?, resource_name), last_synced = ?, last_error = NULL, dirty = 0, dirty_reason = NULL, \n"
                + "deactivated = CASE WHEN ? = 'inactive' THEN ? ELSE NULL END WHERE id = ?",
                haloAssetId, state, hash, siteId, mappingId, StringUtils.abbreviate(resourceName, NAME_MAX), now, state, now, linkId);
    }

    @Override
    public void setState(long linkId, String state, String error) {
        HaloDb.update("UPDATE cloud.halo_asset_link SET state = ?, last_error = ?, dirty = 0, deactivated = CASE WHEN ? = 'inactive' THEN COALESCE(deactivated, ?) ELSE deactivated END WHERE id = ?",
                state, StringUtils.abbreviate(error, ERROR_MAX), state, Instant.now(), linkId);
    }

    @Override
    public void adopt(long linkId, long haloAssetId) {
        HaloDb.update("UPDATE cloud.halo_asset_link SET halo_asset_id = ?, state = 'pending', last_payload_hash = NULL, last_error = NULL, deactivated = NULL, dirty = 1, dirty_reason = 'adopted' WHERE id = ?",
                haloAssetId, linkId);
    }

    @Override
    public void remove(long linkId) {
        HaloDb.update("DELETE FROM cloud.halo_asset_link WHERE id = ?", linkId);
    }

    @Override
    public void markDirty(String type, String uuid, String reason) {
        HaloDb.update("UPDATE cloud.halo_asset_link SET dirty = 1, dirty_reason = ? WHERE resource_type = ? AND resource_uuid = ?", StringUtils.abbreviate(reason, NAME_MAX), type, uuid);
    }

    @Override
    public void clearDirty(String type, String uuid) {
        HaloDb.update("UPDATE cloud.halo_asset_link SET dirty = 0, dirty_reason = NULL WHERE resource_type = ? AND resource_uuid = ?", type, uuid);
    }

    @Override
    public List<String> dirtyResourceUuids(String type) {
        List<String> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT DISTINCT resource_uuid FROM cloud.halo_asset_link WHERE dirty = 1 AND resource_type = ?", type)) {
            out.add(r.str("resource_uuid"));
        }
        return out;
    }

    @Override
    public Map<String, Long> countByState() {
        Map<String, Long> m = new LinkedHashMap<>();
        for (Row r : HaloDb.query("SELECT state, COUNT(*) AS n FROM cloud.halo_asset_link GROUP BY state ORDER BY state")) {
            m.put(r.str("state"), r.lng("n", 0));
        }
        return m;
    }
}
