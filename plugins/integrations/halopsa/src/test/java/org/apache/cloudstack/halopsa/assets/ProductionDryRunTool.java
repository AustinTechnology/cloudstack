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

import static org.junit.Assume.assumeNotNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.apache.cloudstack.halopsa.assets.AssetTestSupport.MemStore;
import org.apache.cloudstack.halopsa.assets.model.AssetTypeMap;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.HaloAssetIndex;
import org.apache.cloudstack.halopsa.assets.plan.PlanItem;
import org.apache.cloudstack.halopsa.assets.sync.AssetSyncEngine;
import org.apache.cloudstack.halopsa.core.client.CallBudget;
import org.apache.cloudstack.halopsa.core.client.HaloConnection;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.core.client.HaloRestClient;
import org.apache.cloudstack.halopsa.core.client.HaloTokenCache;
import org.apache.cloudstack.halopsa.core.mapping.MappingResolver;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Evidence tool, not a unit test: runs the assets planner against the real production inventory (exported read-only from CloudStack) and
 * production Halo, with READS ONLY. Skipped unless {@code -Dhalopsa.dryrun.dir=<dir>} is given (and the HALOPSA_* environment is set).
 * Every Halo write is refused twice: the REST client is built with writes not live, and the writer handed to the engine throws.
 * Run: {@code mvn -o -pl plugins/integrations/halopsa test -Dtest=ProductionDryRunTool -Dhalopsa.dryrun.dir=/tmp/halo-dryrun}.
 */
public class ProductionDryRunTool {
    private static final ObjectMapper M = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    /** The mapping rows start at 2026-11-29 00:00 UTC (08:00 AWST), so the plan is evaluated as at that moment. */
    private static final Instant AT = Instant.parse("2026-11-29T00:00:01Z");

    /** Counts every read the engine makes, so the evidence states exactly how many calls hit Halo. */
    static class Counting implements HaloClient {
        final HaloClient inner;
        final Map<String, Integer> calls = new TreeMap<>();

        Counting(HaloClient inner) {
            this.inner = inner;
        }

        private void count(String what) {
            calls.merge(what, 1, Integer::sum);
        }

        @Override
        public JsonNode get(String path, Map<String, String> params, CallClass callClass) {
            count("GET " + path);
            return inner.get(path, params, callClass);
        }

        @Override
        public PagedResult page(String path, Map<String, String> params, String listKey, int pageSize, CallClass callClass) {
            PagedResult r = inner.page(path, params, listKey, pageSize, callClass);
            count("LIST " + path + " (rows " + r.getRows().size() + ")");
            return r;
        }

        @Override
        public JsonNode getById(String type, long id, Map<String, String> params, CallClass callClass) {
            count("GET " + type + "/{id}");
            return inner.getById(type, id, params, callClass);
        }

        @Override
        public boolean isConfigured() {
            return inner.isConfigured();
        }
    }

    private static String env(String k) {
        String v = System.getenv(k);
        return v == null || v.isEmpty() ? null : v;
    }

    private static String tag(String uuid) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(uuid.getBytes(StandardCharsets.UTF_8));
            return String.format("vm-%02x%02x%02x", d[0], d[1], d[2]);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void planAgainstProduction() throws Exception {
        String dir = System.getProperty("halopsa.dryrun.dir");
        assumeNotNull(dir, env("HALOPSA_BASE_URL"), env("HALOPSA_CLIENT_ID"), env("HALOPSA_CLIENT_SECRET"));
        File d = new File(dir);
        HaloConnection conn = new HaloConnection(env("HALOPSA_BASE_URL"), null, env("HALOPSA_TENANT"), env("HALOPSA_CLIENT_ID"), env("HALOPSA_CLIENT_SECRET"), "all");
        HaloMetrics noMetrics = new HaloMetrics() {
            @Override
            public void counter(String name, double increment, String... labels) {
            }

            @Override
            public void gauge(String name, double value, String... labels) {
            }
        };
        HaloRestClient rest = new HaloRestClient(() -> conn, new HaloTokenCache(), new CallBudget(() -> 60, 10, System::currentTimeMillis, Thread::sleep), () -> 30,
                () -> Boolean.FALSE, noMetrics, Thread::sleep);
        Counting halo = new Counting(rest);

        Map<String, String> vmDomain = new HashMap<>();
        List<VmSnapshot> vms = loadVms(new File(d, "vms.json"), vmDomain);
        Map<String, Long> domainIds = new HashMap<>();
        Map<Long, Long> parent = new HashMap<>();
        Map<String, String> domainPath = new HashMap<>();
        JsonNode doms = M.readTree(new File(d, "domains.json"));
        long n = 0;
        for (JsonNode dn : doms) {
            domainIds.put(dn.get("uuid").asText(), ++n);
            domainPath.put(dn.get("uuid").asText(), dn.get("path").asText());
        }
        for (JsonNode dn : doms) {
            if (dn.hasNonNull("parent")) {
                parent.put(domainIds.get(dn.get("uuid").asText()), domainIds.get(dn.get("parent").asText()));
            }
        }
        for (VmSnapshot v : vms) {
            String du = vmDomain.get(v.uuid);
            v.domainId = domainIds.get(du);
            v.domainPath = domainPath.get(du);
        }
        List<MappingRow> rows = mappingRows(new File(d, "mapping-rows.json"), vms, domainIds, domainPath, vmDomain);
        CustomerMappingService mappings = new CustomerMappingService() {
            @Override
            public Optional<Resolution> resolve(ResourceRef ref, Instant at) {
                List<Long> chain = new ArrayList<>();
                for (Long c = ref.getDomainId(); c != null; c = parent.get(c)) {
                    chain.add(c);
                }
                return MappingResolver.resolve(rows, ref, chain, at).map(Resolution::new);
            }

            @Override
            public List<Optional<Resolution>> resolveDays(ResourceRef ref, java.time.LocalDate from, java.time.LocalDate to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<MappingRow> forClient(long haloClientId, Instant at) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.Set<Long> clientsForDomain(long domainId, Instant at) {
                throw new UnsupportedOperationException();
            }
        };
        HaloWriter refuseWrites = intent -> {
            throw new AssertionError("the dry-run tool must never write to Halo: " + intent.getNaturalKey());
        };
        // Q6 is open: no Halo asset type exists yet, so the type is unconfigured and every create is blocked. The field ids below are placeholders that
        // only show the payload shape.
        AssetTypeMap tm = new AssetTypeMap();
        tm.keyFieldId = 9100L;
        tm.inactiveStatusId = 9199L;
        long f = 9101;
        for (String a : new String[] {"name", "displayname", "instancename", "state", "zone", "hypervisor", "cluster", "vcpu", "ramgb", "diskgb", "disk.standardssd", "disk.premiumhdd",
            "disk.standardhdd", "nicips", "publicips", "os", "offering", "domainpath", "account", "serviceclass", "backupoffering", "created", "lastsynced"}) {
            tm.fieldMap.put(a, f++);
        }
        AssetSyncEngine engine = new AssetSyncEngine(halo, refuseWrites, x -> Mode.DRYRUN, mappings, org.mockito.Mockito.mock(HistoryService.class),
                org.mockito.Mockito.mock(HaloAlerts.class), noMetrics, new MemStore(), () -> vms, () -> tm).withClock(() -> AT);
        List<PlanItem> plan = engine.plan(null, false);

        Map<String, Integer> byAction = new TreeMap<>();
        Map<String, Integer> byClass = new TreeMap<>();
        Map<Long, Integer> createsPerClient = new TreeMap<>();
        int blocked = 0;
        int noSite = 0;
        for (PlanItem p : plan) {
            byAction.merge(p.action.name(), 1, Integer::sum);
            if (p.serviceClass != null) {
                byClass.merge(p.action.name() + "/" + p.serviceClass, 1, Integer::sum);
            }
            if (p.action == PlanItem.Action.CREATE) {
                createsPerClient.merge(p.clientId, 1, Integer::sum);
                if (p.blocked != null) {
                    blocked++;
                }
                if (p.siteId == null) {
                    noSite++;
                }
            }
        }
        // reads that prove the lookup paths against real Halo (counts and shapes only)
        Map<String, Object> probes = new LinkedHashMap<>();
        Map<Long, String> clientState = new TreeMap<>();
        for (Long c : createsPerClient.keySet()) {
            JsonNode cl = halo.getById("Client", c, null, CallClass.POLL);
            clientState.put(c, cl == null ? "missing" : cl.path("inactive").asBoolean(false) ? "inactive" : "active");
        }
        probes.put("clients_checked", clientState.size());
        Map<String, Integer> cs = new TreeMap<>();
        for (String s : clientState.values()) {
            cs.merge(s, 1, Integer::sum);
        }
        probes.put("client_state", cs);
        Long probeType = Long.valueOf(System.getProperty("halopsa.dryrun.probetype", "145"));
        HaloAssetIndex scan = HaloAssetIndex.scan(halo, probeType);
        probes.put("scan_type_" + probeType + "_rows", scan.size());
        probes.put("scan_complete", scan.isComplete());
        String someInventory = null;
        for (Long c : new Long[] {1L}) {
            Map<String, String> p = new LinkedHashMap<>();
            p.put("assettype_id", String.valueOf(probeType));
            p.put("includeinactive", "true");
            PagedResult first = halo.page("Asset", p, "assets", 50, CallClass.POLL);
            for (JsonNode r : first.getRows()) {
                String inv = HaloJson.text(r, "inventory_number");
                if (inv != null && !inv.isEmpty()) {
                    someInventory = inv;
                    break;
                }
            }
        }
        if (someInventory != null) {
            Map<String, String> p = new LinkedHashMap<>();
            p.put("inventory_number", someInventory);
            p.put("includeinactive", "true");
            PagedResult hit = halo.page("Asset", p, "assets", 50, CallClass.POLL);
            int exact = 0;
            for (JsonNode r : hit.getRows()) {
                if (someInventory.equals(HaloJson.text(r, "inventory_number"))) {
                    exact++;
                }
            }
            probes.put("inventory_filter_known_value_rows_returned", hit.getRows().size());
            probes.put("inventory_filter_known_value_exact_matches", exact);
            probes.put("inventory_filter_record_count", hit.getRecordCount());
        }
        Map<String, String> miss = new LinkedHashMap<>();
        miss.put("inventory_number", "00000000-0000-0000-0000-000000000000");
        miss.put("includeinactive", "true");
        PagedResult none = halo.page("Asset", miss, "assets", 50, CallClass.POLL);
        probes.put("inventory_filter_unknown_value_rows_returned", none.getRows().size());
        probes.put("inventory_filter_unknown_value_record_count", none.getRecordCount());
        if (!scan.isComplete() || scan.size() == 0) {
            probes.put("note", "type scan empty or incomplete");
        } else {
            Long anyId = null;
            Map<String, String> p = new LinkedHashMap<>();
            p.put("assettype_id", String.valueOf(probeType));
            PagedResult first = halo.page("Asset", p, "assets", 50, CallClass.POLL);
            if (!first.getRows().isEmpty()) {
                anyId = HaloJson.idOrNull(first.getRows().get(0), "id");
            }
            if (anyId != null) {
                Map<String, String> det = new LinkedHashMap<>();
                det.put("includedetails", "true");
                JsonNode a = halo.getById("Asset", anyId, det, CallClass.POLL);
                List<String> fieldKeys = new ArrayList<>();
                if (a != null && a.path("fields").isArray() && a.path("fields").size() > 0) {
                    a.path("fields").get(0).fieldNames().forEachRemaining(fieldKeys::add);
                }
                probes.put("asset_detail_fields_keys", fieldKeys);
                probes.put("asset_list_row_keys_have_inventory_client_site_type_inactive",
                        first.getRows().get(0).has("inventory_number") && first.getRows().get(0).has("client_id") && first.getRows().get(0).has("site_id")
                                && first.getRows().get(0).has("assettype_id") && first.getRows().get(0).has("inactive"));
            }
        }

        ObjectNode summary = M.createObjectNode();
        summary.put("when", Instant.now().toString());
        summary.put("mode", "reads only; REST client built with writes not live; writer refuses every submit");
        summary.put("cloudstack_vms", vms.size());
        summary.put("mapping_rows_used", rows.size());
        summary.set("plan_by_action", M.valueToTree(byAction));
        summary.set("plan_by_action_and_class", M.valueToTree(byClass));
        summary.put("creates_total", byAction.getOrDefault("CREATE", 0));
        summary.put("creates_blocked", blocked);
        summary.put("creates_without_site", noSite);
        summary.put("clients_with_creates", createsPerClient.size());
        summary.set("creates_per_client", M.valueToTree(createsPerClient));
        summary.set("halo_calls", M.valueToTree(halo.calls));
        summary.set("probes", M.valueToTree(probes));
        Files.write(new File(d, "plan-summary.json").toPath(), M.writeValueAsBytes(summary));

        ArrayNode full = M.createArrayNode();
        for (PlanItem p : plan) {
            ObjectNode o = full.addObject();
            o.put("action", p.action.name());
            o.put("vm", p.resourceName);
            o.put("vmUuid", p.resourceUuid);
            o.put("clientId", p.clientId == null ? 0 : p.clientId);
            o.put("siteId", p.siteId == null ? 0 : p.siteId);
            o.put("serviceClass", p.serviceClass);
            o.put("reason", p.reason);
            o.put("blocked", p.blocked);
            if (p.payload != null) {
                o.set("payload", M.readTree(p.payload).get(0));
            }
        }
        Files.write(new File(d, "plan-full.json").toPath(), M.writeValueAsBytes(full));

        // redacted sample: names and addresses masked, shapes and numbers kept
        ArrayNode sample = M.createArrayNode();
        Map<String, Integer> taken = new HashMap<>();
        for (PlanItem p : plan) {
            if (taken.merge(p.action.name(), 1, Integer::sum) > 2) {
                continue;
            }
            ObjectNode o = sample.addObject();
            o.put("action", p.action.name());
            o.put("vm", tag(p.resourceUuid));
            o.put("haloClientId", p.clientId == null ? 0 : p.clientId);
            o.put("haloSiteId", p.siteId == null ? 0 : p.siteId);
            o.put("serviceClass", p.serviceClass);
            o.put("reason", p.reason);
            o.put("blocked", p.blocked);
            if (p.payload != null) {
                ObjectNode a = (ObjectNode) M.readTree(p.payload).get(0);
                a.put("inventory_number", "<vm uuid>");
                a.put("key_field", "<vm uuid>");
                for (JsonNode fld : a.get("fields")) {
                    String v = fld.get("value").asText();
                    if (!v.matches("[0-9]+(\\.[0-9]+)?|Running|Stopped|External|customer|managed-service")) {
                        ((ObjectNode) fld).put("value", "<masked " + v.length() + " chars>");
                    }
                }
                o.set("asset", a);
            }
        }
        Files.write(new File(d, "plan-sample-redacted.json").toPath(), M.writeValueAsBytes(sample));
        System.out.println("DRYRUN-SUMMARY " + M.writeValueAsString(summary));
    }

    private static List<VmSnapshot> loadVms(File f, Map<String, String> vmDomain) throws Exception {
        List<VmSnapshot> out = new ArrayList<>();
        for (JsonNode j : M.readTree(f)) {
            VmSnapshot v = new VmSnapshot();
            v.uuid = j.get("uuid").asText();
            v.name = text(j, "name");
            v.displayName = text(j, "displayName");
            v.instanceName = text(j, "instanceName");
            v.state = text(j, "state");
            v.zone = text(j, "zone");
            v.hypervisor = text(j, "hypervisor");
            v.cluster = text(j, "cluster");
            v.vcpu = j.path("vcpu").asInt();
            v.ramMb = j.path("ramMb").asLong();
            v.account = text(j, "account");
            vmDomain.put(v.uuid, text(j, "domainUuid"));
            v.projectUuid = null;
            v.serviceOffering = text(j, "serviceOffering");
            v.template = text(j, "template");
            v.os = text(j, "os");
            v.backupOffering = text(j, "backupOffering");
            v.created = j.hasNonNull("created") ? java.time.OffsetDateTime.parse(j.get("created").asText().replaceAll("\\+0000$", "Z").replaceAll("([+-]\\d\\d)(\\d\\d)$", "$1:$2")).toInstant() : null;
            for (JsonNode dk : j.path("disks")) {
                v.disks.add(new VmSnapshot.Disk(text(dk, "name"), dk.path("sizeGb").asLong(), org.apache.cloudstack.halopsa.assets.plan.AssetAttributes.tierOf(text(dk, "offering"))));
            }
            j.path("nicIps").forEach(x -> v.nicIps.add(x.asText()));
            j.path("publicIps").forEach(x -> v.publicIps.add(x.asText()));
            out.add(v);
        }
        return out;
    }

    private static String text(JsonNode j, String k) {
        return j.hasNonNull(k) ? j.get(k).asText() : null;
    }

    /** The rows importHaloCustomerMappings would create: confirmed rows with a Halo client; VM rows resolved by exact name within their domain. */
    private static List<MappingRow> mappingRows(File f, List<VmSnapshot> vms, Map<String, Long> domainIds, Map<String, String> domainPath,
            Map<String, String> vmDomain) throws Exception {
        List<MappingRow> rows = new ArrayList<>();
        long id = 0;
        for (JsonNode r : M.readTree(f)) {
            if (!"confirmed".equals(r.path("status").asText()) || !r.hasNonNull("halo_client_id")) {
                continue;
            }
            MappingRow m = new MappingRow().setId(++id).setUuid("row" + id).setHaloClientId(r.get("halo_client_id").asLong())
                    .setServiceClass(ServiceClass.fromDb(r.get("service_class").asText())).setBillable(r.path("billable").asBoolean(false)).setValidFrom(Instant.parse("2026-11-29T00:00:00Z"));
            if ("domain".equals(r.get("scope").asText())) {
                Long did = domainIds.get(r.get("domain_uuid").asText());
                if (did == null) {
                    continue;
                }
                m.setScope(Scope.DOMAIN).setDomainId(did);
            } else {
                String want = r.get("resource_name").asText();
                String path = r.path("resource_domain_path").asText("");
                String found = null;
                for (VmSnapshot v : vms) {
                    if (want.equals(v.name) && path.equals(domainPath.get(vmDomain.get(v.uuid)))) {
                        found = v.uuid;
                    }
                }
                if (found == null) {
                    continue;
                }
                m.setScope(Scope.RESOURCE).setResourceType("VirtualMachine").setResourceUuid(found);
            }
            rows.add(m);
        }
        return rows;
    }
}
