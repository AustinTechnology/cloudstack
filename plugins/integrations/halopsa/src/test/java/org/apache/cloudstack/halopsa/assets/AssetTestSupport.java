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
package org.apache.cloudstack.halopsa.assets;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.apache.cloudstack.halopsa.assets.model.AssetLink;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.store.AssetLinkStore;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ServiceClass;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Shared test doubles: P0 fixtures, a Halo stand-in that serves them, an in-memory link store, VM and mapping builders. */
final class AssetTestSupport {
    static final ObjectMapper MAPPER = new ObjectMapper();
    static final long TYPE_ID = 777;
    static final long KEY_FIELD = 9001;

    private AssetTestSupport() {
    }

    static JsonNode fixture(String name) {
        try (InputStream in = AssetTestSupport.class.getResourceAsStream("/halopsa/fixtures/assets/" + name)) {
            return MAPPER.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The P0 asset list row (a real Halo shape) reused as a template for a CloudStack VM asset. */
    static ObjectNode haloAsset(long id, String inventory, long client, Long site, boolean inactive) {
        ObjectNode row = (ObjectNode) fixture("assets_page.json").get("assets").get(0).deepCopy();
        row.put("id", id);
        row.put("inventory_number", inventory);
        row.put("client_id", client);
        row.put("site_id", site == null ? 0 : site);
        row.put("assettype_id", TYPE_ID);
        row.put("inactive", inactive);
        return row;
    }

    static AssetTypeMap typeMap(boolean configured) {
        AssetTypeMap tm = new AssetTypeMap();
        tm.enabled = configured;
        tm.assetTypeId = configured ? TYPE_ID : null;
        tm.keyFieldId = KEY_FIELD;
        tm.inactiveStatusId = 5L;
        tm.fieldMap.put("vcpu", 11L);
        tm.fieldMap.put("ramgb", 12L);
        tm.fieldMap.put("lastsynced", 19L);
        return tm;
    }

    static VmSnapshot vm(String uuid, String name) {
        VmSnapshot v = new VmSnapshot();
        v.uuid = uuid;
        v.name = name;
        v.displayName = name;
        v.instanceName = "i-2-" + name;
        v.state = "Running";
        v.zone = "Western Australia";
        v.hypervisor = "External";
        v.cluster = "pve-cluster";
        v.vcpu = 4;
        v.ramMb = 8192;
        v.domainId = 10;
        v.accountId = 20;
        v.domainPath = "ROOT/Acme";
        v.account = "acme";
        v.disks.add(new VmSnapshot.Disk("ROOT-1", 50, "disk.standardssd"));
        v.disks.add(new VmSnapshot.Disk("DATA-1", 200, "disk.premiumhdd"));
        v.nicIps.add("10.0.0.5");
        v.created = Instant.parse("2026-10-01T00:00:00Z");
        return v;
    }

    static Optional<Resolution> mapped(long client, ServiceClass cls, Long site) {
        MappingRow row = new MappingRow().setId(5).setUuid("m5").setScope(Scope.DOMAIN).setDomainId(10L).setHaloClientId(client).setServiceClass(cls).setHaloSiteId(site)
                .setValidFrom(Instant.parse("2026-11-29T00:00:00Z"));
        return Optional.of(new Resolution(row));
    }

    static AssetLink link(long id, String vmUuid, long client, Long assetId, String state, String hash) {
        AssetLink l = new AssetLink();
        l.id = id;
        l.uuid = "l" + id;
        l.resourceType = VmSnapshot.TYPE;
        l.resourceUuid = vmUuid;
        l.resourceName = vmUuid;
        l.clientId = client;
        l.haloAssetId = assetId;
        l.state = state;
        l.lastHash = hash;
        l.domainId = 10;
        l.accountId = 20;
        return l;
    }

    /** A Halo stand-in: serves the given assets for {@code GET /Asset} whatever the filters (like an endpoint with no exact filter), and sites for {@code GET /Site}. */
    static class FakeHalo implements HaloClient {
        final List<JsonNode> assets = new ArrayList<>();
        final List<JsonNode> sites = new ArrayList<>();
        final List<String> calls = new ArrayList<>();
        boolean incomplete;
        boolean configured = true;

        @Override
        public JsonNode get(String path, Map<String, String> params, CallClass callClass) {
            calls.add("GET " + path);
            return null;
        }

        @Override
        public PagedResult page(String path, Map<String, String> params, String listKey, int pageSize, CallClass callClass) {
            calls.add("PAGE " + path + " " + (params == null ? "" : new LinkedHashMap<>(params)));
            if ("Asset".equals(path)) {
                return new PagedResult(new ArrayList<>(assets), incomplete, assets.size());
            }
            List<JsonNode> out = new ArrayList<>();
            if ("Site".equals(path)) {
                for (JsonNode s : sites) {
                    if (params != null && String.valueOf(s.path("client_id").asLong()).equals(params.get("client_id"))) {
                        out.add(s);
                    }
                }
            }
            return new PagedResult(out, false, out.size());
        }

        @Override
        public JsonNode getById(String type, long id, Map<String, String> params, CallClass callClass) {
            calls.add("GET " + type + "/" + id);
            for (JsonNode a : assets) {
                if ("Asset".equals(type) && a.path("id").asLong() == id) {
                    return a;
                }
            }
            return null;
        }

        @Override
        public boolean isConfigured() {
            return configured;
        }
    }

    /** In-memory {@link AssetLinkStore}. */
    static class MemStore implements AssetLinkStore {
        final List<AssetLink> links = new ArrayList<>();
        final List<String> dirty = new ArrayList<>();
        private long seq = 100;

        @Override
        public List<AssetLink> all() {
            return new ArrayList<>(links);
        }

        @Override
        public List<AssetLink> forResource(String type, String uuid) {
            List<AssetLink> out = new ArrayList<>();
            for (AssetLink l : links) {
                if (l.resourceType.equals(type) && l.resourceUuid.equals(uuid)) {
                    out.add(l);
                }
            }
            return out;
        }

        @Override
        public AssetLink findByUuid(String linkUuid) {
            for (AssetLink l : links) {
                if (l.uuid.equals(linkUuid)) {
                    return l;
                }
            }
            return null;
        }

        @Override
        public AssetLink ensureLink(PlanItem p) {
            for (AssetLink l : links) {
                if (l.resourceUuid.equals(p.resourceUuid) && l.clientId == p.clientId) {
                    return l;
                }
            }
            AssetLink l = link(++seq, p.resourceUuid, p.clientId, null, AssetLink.PENDING, null);
            l.uuid = UUID.randomUUID().toString();
            links.add(l);
            return l;
        }

        private AssetLink byId(long id) {
            for (AssetLink l : links) {
                if (l.id == id) {
                    return l;
                }
            }
            throw new IllegalStateException("no link " + id);
        }

        @Override
        public void recordSynced(long linkId, Long haloAssetId, String state, String hash, Long siteId, Long mappingId, String resourceName) {
            AssetLink l = byId(linkId);
            l.haloAssetId = haloAssetId != null ? haloAssetId : l.haloAssetId;
            l.state = state;
            l.lastHash = hash != null ? hash : l.lastHash;
            l.siteId = siteId != null ? siteId : l.siteId;
            l.lastError = null;
            l.dirty = false;
        }

        @Override
        public void setState(long linkId, String state, String error) {
            AssetLink l = byId(linkId);
            l.state = state;
            l.lastError = error;
        }

        @Override
        public void adopt(long linkId, long haloAssetId) {
            AssetLink l = byId(linkId);
            l.haloAssetId = haloAssetId;
            l.state = AssetLink.PENDING;
            l.lastHash = null;
        }

        @Override
        public void remove(long linkId) {
            links.remove(byId(linkId));
        }

        @Override
        public void markDirty(String type, String uuid, String reason) {
            dirty.add(uuid);
        }

        @Override
        public void clearDirty(String type, String uuid) {
            dirty.remove(uuid);
        }

        @Override
        public List<String> dirtyResourceUuids(String type) {
            return new ArrayList<>(dirty);
        }

        @Override
        public Map<String, Long> countByState() {
            Map<String, Long> m = new LinkedHashMap<>();
            for (AssetLink l : links) {
                m.merge(l.state, 1L, Long::sum);
            }
            return m;
        }
    }
}
