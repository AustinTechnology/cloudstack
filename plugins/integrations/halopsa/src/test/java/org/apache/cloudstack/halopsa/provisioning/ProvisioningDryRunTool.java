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
package org.apache.cloudstack.halopsa.provisioning;

import static org.junit.Assume.assumeNotNull;

import java.io.File;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.core.client.CallBudget;
import org.apache.cloudstack.halopsa.core.client.HaloConnection;
import org.apache.cloudstack.halopsa.core.client.HaloRestClient;
import org.apache.cloudstack.halopsa.core.client.HaloTokenCache;
import org.apache.cloudstack.halopsa.core.mapping.MappingResolver;
import org.apache.cloudstack.halopsa.provisioning.ProvTestSupport.MemStore;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway;
import org.apache.cloudstack.halopsa.provisioning.exec.EngineDeps;
import org.apache.cloudstack.halopsa.provisioning.exec.EngineSettings;
import org.apache.cloudstack.halopsa.provisioning.exec.MappingAdmin;
import org.apache.cloudstack.halopsa.provisioning.exec.OrderEngine;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan;
import org.apache.cloudstack.halopsa.provisioning.plan.SoView;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Evidence tool, not a unit test: runs the real order engine against production Halo (READS ONLY) and a read-only export of production CloudStack, and
 * writes the would-deploy plans. Skipped unless {@code -Dhalopsa.dryrun.dir=<dir>} is given (and the HALOPSA_* environment is set).
 * Nothing can be created: the REST client is built with writes not live, the writer and the mapping admin throw, and every create method of the gateway throws.
 * Run: {@code mvn -o -pl plugins/integrations/halopsa test -Dtest=ProvisioningDryRunTool -Dhalopsa.dryrun.dir=/tmp/halo-prov-dryrun -Dhalopsa.dryrun.so=15}.
 */
public class ProvisioningDryRunTool {
    private static final ObjectMapper M = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    /** The mapping rows start at 2026-11-29 00:00 UTC. */
    private static final Instant AT = Instant.parse("2026-11-29T00:00:01Z");
    private static final String RULE = "quote.approvalstate=2 AND so.status IN (0)";

    private static String env(String k) {
        String v = System.getenv(k);
        return v == null || v.isEmpty() ? null : v;
    }

    /** Counts every Halo read the engine makes. */
    static class Counting implements HaloClient {
        final HaloClient inner;
        final Map<String, Integer> calls = new TreeMap<>();

        Counting(HaloClient inner) {
            this.inner = inner;
        }

        @Override
        public JsonNode get(String path, Map<String, String> params, CallClass callClass) {
            calls.merge("GET " + path, 1, Integer::sum);
            return inner.get(path, params, callClass);
        }

        @Override
        public PagedResult page(String path, Map<String, String> params, String listKey, int pageSize, CallClass callClass) {
            PagedResult r = inner.page(path, params, listKey, pageSize, callClass);
            calls.merge("LIST " + path + " (rows " + r.getRows().size() + ")", 1, Integer::sum);
            return r;
        }

        @Override
        public JsonNode getById(String type, long id, Map<String, String> params, CallClass callClass) {
            calls.merge("GET " + type + "/{id}", 1, Integer::sum);
            return inner.getById(type, id, params, callClass);
        }

        @Override
        public boolean isConfigured() {
            return inner.isConfigured();
        }
    }

    /** Production CloudStack as exported read-only: every lookup and validation answers from the files, every create throws. */
    static class FileCloud implements DeployGateway {
        final JsonNode inv;
        final JsonNode vms;
        final Map<String, DomainInfo> domainByUuid = new HashMap<>();
        final Map<Long, DomainInfo> domainById = new HashMap<>();
        final Map<String, String> domainParentUuid = new HashMap<>();
        final List<AccountInfo> accounts = new ArrayList<>();
        final Map<String, Long> accountDomain = new HashMap<>();

        FileCloud(JsonNode inv, JsonNode domains, JsonNode vms) {
            this.inv = inv;
            this.vms = vms;
            long n = 0;
            for (JsonNode d : domains) {
                DomainInfo i = new DomainInfo();
                i.id = ++n;
                i.uuid = d.get("uuid").asText();
                i.name = d.get("name").asText();
                i.path = d.get("path").asText();
                domainByUuid.put(i.uuid, i);
                domainById.put(i.id, i);
            }
            long a = 0;
            for (JsonNode ac : inv.get("accounts")) {
                AccountInfo i = new AccountInfo();
                i.id = ++a;
                i.uuid = ac.get("uuid").asText();
                i.name = ac.get("name").asText();
                DomainInfo dom = domainByUuid.get(ac.get("domainid").asText());
                i.domainId = dom == null ? 0 : dom.id;
                accounts.add(i);
            }
        }

        private boolean under(DomainInfo d, long ancestorId) {
            DomainInfo anc = domainById.get(ancestorId);
            return anc != null && d != null && d.path.startsWith(anc.path);
        }

        @Override
        public long rootDomainId() {
            for (DomainInfo d : domainById.values()) {
                if ("ROOT".equals(d.path)) {
                    return d.id;
                }
            }
            return 1;
        }

        @Override
        public Optional<DomainInfo> domainByUuid(String uuid) {
            return Optional.ofNullable(domainByUuid.get(uuid));
        }

        @Override
        public Optional<DomainInfo> domainById(long id) {
            return Optional.ofNullable(domainById.get(id));
        }

        @Override
        public Optional<DomainInfo> findDomain(String name, Long parent) {
            DomainInfo p = domainById.get(parent == null ? rootDomainId() : parent);
            String path = p == null ? "ROOT/" + name : p.path + "/" + name;
            for (DomainInfo d : domainById.values()) {
                if (d.path.equals(path)) {
                    return Optional.of(d);
                }
            }
            return Optional.empty();
        }

        @Override
        public Optional<AccountInfo> accountByUuid(String uuid) {
            return accounts.stream().filter(a -> a.uuid.equals(uuid)).findFirst();
        }

        @Override
        public Optional<AccountInfo> findAccount(String name, long domainId) {
            return accounts.stream().filter(a -> a.name.equals(name) && a.domainId == domainId).findFirst();
        }

        @Override
        public List<AccountInfo> accountsInDomain(long domainId) {
            List<AccountInfo> l = new ArrayList<>();
            for (JsonNode ac : inv.get("accounts")) {
                // project accounts (type 5) are not customers' deploy targets
                if (ac.path("type").asInt() == 5) {
                    continue;
                }
                for (AccountInfo a : accounts) {
                    if (a.uuid.equals(ac.get("uuid").asText()) && a.domainId == domainId) {
                        l.add(a);
                    }
                }
            }
            return l;
        }

        @Override
        public Optional<String> resolveTemplate(String ref, Long domainId, String zone) {
            for (JsonNode t : inv.get("templates")) {
                if (!ref.equals(t.get("uuid").asText()) && !ref.equals(t.get("name").asText()) || "ISO".equals(t.path("format").asText())) {
                    continue;
                }
                boolean open = t.path("public").asBoolean() || t.path("featured").asBoolean();
                DomainInfo owner = domainByUuid.get(t.path("domainid").asText());
                boolean owned = domainId != null && owner != null && under(owner, domainId);
                if (open || owned) {
                    return Optional.of(t.get("uuid").asText());
                }
            }
            return Optional.empty();
        }

        @Override
        public Optional<String> resolveDiskOffering(String ref) {
            for (JsonNode o : inv.get("diskofferings")) {
                if (ref.equals(o.get("uuid").asText()) || ref.equals(o.get("name").asText())) {
                    return Optional.of(o.get("uuid").asText());
                }
            }
            return Optional.empty();
        }

        private boolean netUsable(JsonNode n) {
            String s = n.path("state").asText();
            return "Allocated".equals(s) || "Implemented".equals(s) || "Setup".equals(s);
        }

        @Override
        public Optional<String> resolveNetwork(String ref, Owner owner, String zone) {
            for (JsonNode n : inv.get("networks")) {
                boolean mine = owner.accountName != null && owner.accountName.equals(n.path("account").asText(null));
                if ((ref.equals(n.get("uuid").asText()) || ref.equals(n.get("name").asText())) && netUsable(n) && (mine || "Shared".equals(n.path("type").asText()))) {
                    return Optional.of(n.get("uuid").asText());
                }
            }
            return Optional.empty();
        }

        @Override
        public Optional<NetworkInfo> defaultNetwork(Owner owner, String zone) {
            NetworkInfo only = null;
            int n = 0;
            for (JsonNode j : inv.get("networks")) {
                if (owner.accountName != null && owner.accountName.equals(j.path("account").asText(null)) && netUsable(j) && "Guest".equals(j.path("traffictype").asText())) {
                    only = new NetworkInfo();
                    only.uuid = j.get("uuid").asText();
                    only.name = j.get("name").asText();
                    n++;
                }
            }
            return n == 1 ? Optional.of(only) : Optional.empty();
        }

        @Override
        public Optional<NetworkInfo> findNetwork(String name, long accountId) {
            return Optional.empty();
        }

        @Override
        public OfferingInfo serviceOffering(String uuid) {
            for (JsonNode o : inv.get("serviceofferings")) {
                if (uuid.equals(o.get("uuid").asText())) {
                    OfferingInfo i = new OfferingInfo();
                    i.uuid = uuid;
                    i.name = o.get("name").asText();
                    i.custom = o.path("custom").asBoolean();
                    i.cpu = o.path("cpu").asInt(0);
                    i.ramMb = o.path("ramMb").asInt(0);
                    return i;
                }
            }
            return null;
        }

        @Override
        public List<String> validateCatalog(CatalogItem item) {
            return new ArrayList<>();
        }

        private String zoneProblem(String zoneUuid) {
            for (JsonNode z : inv.get("zones")) {
                if (zoneUuid.equals(z.get("uuid").asText())) {
                    return "enabled".equalsIgnoreCase(z.path("allocationstate").asText()) ? null : "zone " + z.get("name").asText() + " is " + z.path("allocationstate").asText() + ", not Enabled";
                }
            }
            return "zone " + zoneUuid + " does not exist";
        }

        @Override
        public List<String> validateVm(Owner owner, VmSpec s) {
            List<String> p = new ArrayList<>();
            String z = zoneProblem(s.zoneUuid);
            if (z != null) {
                p.add(z);
            }
            for (JsonNode v : vms) {
                if (owner.accountName != null && owner.accountName.equals(v.path("account").asText(null)) && s.name.equalsIgnoreCase(v.path("name").asText()) && !"Destroyed".equals(v.path("state").asText())) {
                    p.add("a VM named " + s.name + " already exists in the account");
                }
                if (s.ip != null) {
                    for (JsonNode ip : v.path("nicIps")) {
                        if (s.ip.equals(ip.asText())) {
                            p.add("IP " + s.ip + " is already in use");
                        }
                    }
                }
            }
            return p;
        }

        @Override
        public List<String> validateNetwork(Owner owner, NetSpec s) {
            List<String> p = new ArrayList<>();
            String z = zoneProblem(s.zoneUuid);
            if (z != null) {
                p.add(z);
            }
            return p;
        }

        @Override
        public List<String> validateHeadroom(Owner owner, Totals t, String zone) {
            List<String> p = new ArrayList<>();
            for (JsonNode a : inv.get("accounts")) {
                if (owner.accountUuid != null && owner.accountUuid.equals(a.get("uuid").asText()) && a.path("vmlimit").asText("").matches("\\d+")) {
                    long limit = a.get("vmlimit").asLong();
                    long have = a.path("vmtotal").asLong();
                    if (have + t.instances > limit) {
                        p.add("account " + a.get("name").asText() + " has " + have + " of " + limit + " instances used; the order needs " + t.instances + " more");
                    }
                }
            }
            for (JsonNode c : inv.get("capacity")) {
                if (c.path("type").asInt(-1) == 0 && c.path("total").asDouble() > 0) {
                    double after = (c.path("used").asDouble() + t.ramMb * 1024.0 * 1024.0) * 100.0 / c.path("total").asDouble();
                    if (after > 90) {
                        p.add(String.format("zone memory would reach %.0f%% (threshold 90%%)", after));
                    }
                }
            }
            return p;
        }

        private static AssertionError no() {
            return new AssertionError("the dry-run tool must not create anything in CloudStack");
        }

        @Override
        public DomainInfo createDomain(String name, Long parent) {
            throw no();
        }

        @Override
        public AccountInfo createAccount(String name, long domainId) {
            throw no();
        }

        @Override
        public void setLimit(AccountInfo account, int resourceType, long max) {
            throw no();
        }

        @Override
        public Optional<VmInfo> findVmByOrderKey(String key) {
            return Optional.empty();
        }

        @Override
        public Optional<VmInfo> vmByUuid(String uuid) {
            return Optional.empty();
        }

        @Override
        public Submitted submitDeployVm(VmSpec spec, Owner owner, VmInfo existing) {
            throw no();
        }

        @Override
        public Submitted submitNetwork(NetSpec spec, Owner owner) {
            throw no();
        }

        @Override
        public JobStatus jobStatus(long jobId) {
            throw no();
        }

        @Override
        public Submitted submitDestroyVm(VmInfo vm) {
            throw no();
        }

        @Override
        public boolean deleteNetwork(String uuid) {
            throw no();
        }
    }

    private static String read(File f) throws java.io.IOException {
        return f.exists() ? new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8) : null;
    }

    private static String uuidByName(JsonNode list, String name) {
        for (JsonNode n : list) {
            if (name.equals(n.get("name").asText())) {
                return n.get("uuid").asText();
            }
        }
        throw new IllegalArgumentException("not in the inventory: " + name);
    }

    private static List<MappingRow> mappingRows(JsonNode rows, Map<String, Long> domainIds) {
        List<MappingRow> out = new ArrayList<>();
        long id = 0;
        for (JsonNode r : rows) {
            if (!"confirmed".equals(r.path("status").asText()) || !r.hasNonNull("halo_client_id") || !"domain".equals(r.get("scope").asText())) {
                continue;
            }
            Long did = domainIds.get(r.get("domain_uuid").asText());
            if (did == null) {
                continue;
            }
            out.add(new MappingRow().setId(++id).setUuid("row" + id).setHaloClientId(r.get("halo_client_id").asLong()).setServiceClass(ServiceClass.fromDb(r.get("service_class").asText()))
                    .setBillable(r.path("billable").asBoolean(false)).setValidFrom(Instant.parse("2026-11-29T00:00:00Z")).setScope(Scope.DOMAIN).setDomainId(did)
                    .setDomainUuid(r.get("domain_uuid").asText()));
        }
        return out;
    }

    private static OrderEngine engine(HaloClient halo, FileCloud cloud, MemStore store, List<MappingRow> rows, String approvalRule) {
        Map<Long, Long> parent = new HashMap<>();
        for (DeployGateway.DomainInfo d : cloud.domainById.values()) {
            int cut = d.path.lastIndexOf('/');
            if (cut > 0) {
                String pp = d.path.substring(0, cut);
                for (DeployGateway.DomainInfo q : cloud.domainById.values()) {
                    if (q.path.equals(pp)) {
                        parent.put(d.id, q.id);
                    }
                }
            }
        }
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
                List<MappingRow> l = new ArrayList<>();
                for (MappingRow r : rows) {
                    if (r.getHaloClientId() == haloClientId && r.isValidAt(at)) {
                        l.add(r);
                    }
                }
                return l;
            }

            @Override
            public java.util.Set<Long> clientsForDomain(long domainId, Instant at) {
                throw new UnsupportedOperationException();
            }
        };
        HaloWriter refuse = intent -> {
            throw new AssertionError("the dry-run tool must never write to Halo: " + intent.getNaturalKey());
        };
        HistoryService history = new HistoryService() {
            @Override
            public void record(ResourceRef resource, org.apache.cloudstack.halopsa.spi.Feature feature, String eventType, String description, Long userId, Long outboxId) {
            }

            @Override
            public void record(String resourceType, String resourceKey, org.apache.cloudstack.halopsa.spi.Feature feature, String eventType, String description, Long userId, Long outboxId) {
            }
        };
        HaloAlerts alerts = (key, state, subject, body) -> { };
        HaloMetrics metrics = new HaloMetrics() {
            @Override
            public void counter(String name, double increment, String... labels) {
            }

            @Override
            public void gauge(String name, double value, String... labels) {
            }
        };
        TicketLinks tickets = new TicketLinks() {
            @Override
            public TicketRef openOrCorrelate(TicketIntent intent) {
                return new TicketRef(0, null);
            }

            @Override
            public void addNote(TicketRef ref, String note, boolean publicNote) {
            }

            @Override
            public void resolve(TicketRef ref, String reason) {
            }
        };
        AssetLinks assets = new AssetLinks() {
            @Override
            public Optional<Long> haloAssetId(ResourceRef ref) {
                return Optional.empty();
            }

            @Override
            public void markDirty(ResourceRef ref, String reason) {
            }

            @Override
            public HaloWriteResult ensureAsset(ResourceRef ref) {
                return new HaloWriteResult(0, null, OutboxState.rejected, null, "dry-run");
            }

            @Override
            public boolean isDefault() {
                return true;
            }
        };
        BillingQuantities billing = new BillingQuantities() {
            @Override
            public Map<org.apache.cloudstack.halopsa.spi.SkuKey, java.math.BigDecimal> currentQuantities(long haloClientId) {
                return new HashMap<>();
            }

            @Override
            public boolean isDefault() {
                return true;
            }
        };
        MappingAdmin admin = new MappingAdmin() {
            @Override
            public boolean isMapped(long domainId, long haloClientId) {
                return false;
            }

            @Override
            public void mapDomain(String domainUuid, long haloClientId) {
                throw new AssertionError("the dry-run tool must not map anything");
            }
        };
        EngineSettings settings = new ProvTestSupport.Settings() {
            {
                mode = Mode.DRYRUN;
                requireApproval = true;
                rule = approvalRule;
            }

            @Override
            public Map<Long, String> componentItems() {
                Map<Long, String> m = new HashMap<>();
                m.put(565L, "vcpu");
                m.put(566L, "ramgb");
                m.put(567L, "ssdgb");
                m.put(568L, "splavcpu");
                m.put(569L, "ipv4");
                return m;
            }
        };
        Clock clock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return AT;
            }
        };
        Supplier<TicketLinks> t = () -> tickets;
        Supplier<AssetLinks> a = () -> assets;
        Supplier<BillingQuantities> b = () -> billing;
        return new OrderEngine(new EngineDeps(halo, refuse, mappings, history, alerts, metrics, t, a, b, store, cloud, admin, (type, text, user) -> { }, settings, clock));
    }

    private static ObjectNode orderJson(OrderRow o) throws Exception {
        ObjectNode n = M.createObjectNode();
        n.put("salesOrder", o.soId);
        n.put("haloClientId", o.clientId);
        n.put("state", o.state.name());
        n.put("statusNote", o.statusNote);
        n.put("planRevision", o.planRevision);
        if (o.needsInputJson != null) {
            n.set("needsInput", M.readTree(o.needsInputJson));
        }
        if (o.planJson != null) {
            n.set("plan", M.readTree(OrderPlan.fromJson(o.planJson).toJson()));
        }
        return n;
    }

    @Test
    public void planAgainstProduction() throws Exception {
        String dir = System.getProperty("halopsa.dryrun.dir");
        assumeNotNull(dir, env("HALOPSA_BASE_URL"), env("HALOPSA_CLIENT_ID"), env("HALOPSA_CLIENT_SECRET"));
        long soId = Long.parseLong(System.getProperty("halopsa.dryrun.so", "15"));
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
        HaloRestClient rest = new HaloRestClient(() -> conn, new HaloTokenCache(), new CallBudget(() -> 60, 10, System::currentTimeMillis, Thread::sleep), () -> 30, () -> Boolean.FALSE, noMetrics,
                Thread::sleep);
        Counting halo = new Counting(rest);
        JsonNode inv = M.readTree(new File(d, "cs-inventory.json"));
        FileCloud cloud = new FileCloud(inv, M.readTree(new File(d, "domains.json")), M.readTree(new File(d, "vms.json")));
        Map<String, Long> domainIds = new HashMap<>();
        for (DeployGateway.DomainInfo di : cloud.domainById.values()) {
            domainIds.put(di.uuid, di.id);
        }
        List<MappingRow> rows = mappingRows(M.readTree(new File(d, "mapping-rows.json")), domainIds);
        ObjectNode result = M.createObjectNode();
        result.put("when", Instant.now().toString());
        result.put("mode", "reads only: REST client built with writes not live; writer, mapping admin and every gateway create throw");
        result.put("mappingRowsUsed", rows.size());

        // S0: production as it is configured today: nothing is mapped in the order catalogue
        MemStore empty = new MemStore();
        OrderEngine e0 = engine(halo, cloud, empty, rows, RULE);
        String pollEmpty = e0.poll();
        ObjectNode s0 = result.putObject("s0_production_as_configured");
        s0.put("poll", pollEmpty);
        s0.put("ordersTracked", empty.all().size());
        PagedResult all = halo.page("SalesOrder", new LinkedHashMap<>(), "salesorders", 50, CallClass.POLL);
        int open = 0;
        for (JsonNode n : all.getRows()) {
            SoView v = SoView.parse(n);
            if (v.isClosed()) {
                continue;
            }
            open++;
            JsonNode detail = halo.getById("SalesOrder", v.id, java.util.Collections.singletonMap("includedetails", "true"), CallClass.POLL);
            String why = e0.eligibility(SoView.parse(detail));
            ObjectNode so = s0.withArray("openSalesOrders").addObject();
            so.put("id", v.id);
            so.put("clientId", v.clientId);
            so.put("status", v.status);
            so.put("approvedInHalo", why == null);
            so.put("why", why);
        }
        s0.put("salesOrdersListed", all.getRows().size());
        s0.put("openCount", open);

        // S1-S3: a hypothetical catalogue map (evidence input only): Halo item 1 deploys a small Alma Linux VM
        MemStore store = new MemStore();
        CatalogItem vm = new CatalogItem();
        vm.haloItemId = Long.parseLong(System.getProperty("halopsa.dryrun.item", "1"));
        vm.kind = CatalogItem.VM;
        vm.zoneUuid = uuidByName(inv.get("zones"), "Western Australia");
        vm.serviceOfferingUuid = uuidByName(inv.get("serviceofferings"), "Standard-S-SSD-HA-G10-P");
        vm.diskOfferingUuid = uuidByName(inv.get("diskofferings"), "Standard SSD");
        vm.templateUuid = uuidByName(inv.get("templates"), "AlmaLinux 9");
        store.saveCatalog(vm);
        OrderEngine e1 = engine(halo, cloud, store, rows, RULE);
        halo.calls.clear();
        e1.poll();
        ObjectNode s1 = result.putObject("s1_with_the_evidence_catalogue");
        s1.put("note", "HYPOTHETICAL: production has no order catalogue yet. Halo item " + vm.haloItemId + " is mapped to VM Standard-S-SSD-HA-G10-P / AlmaLinux 9 / Standard SSD only for this run");
        for (OrderRow o : store.all()) {
            s1.withArray("orders").add(orderJson(o));
        }
        s1.set("haloCalls", M.valueToTree(halo.calls));
        OrderRow o = store.findBySo(soId);
        if (o != null) {
            String overrides = read(new File(d, "overrides.json"));
            if (overrides != null && o.state != org.apache.cloudstack.halopsa.provisioning.model.OrderState.AWAITING_APPROVAL) {
                o = e1.updatePlan(o.uuid, o.planRevision, overrides, null);
            }
            ObjectNode s2 = result.putObject("s2_after_the_administrator_supplied_input");
            s2.set("order", orderJson(o));
            s2.put("overridesGiven", overrides);
            if (o.state == org.apache.cloudstack.halopsa.provisioning.model.OrderState.AWAITING_APPROVAL) {
                ObjectNode s3 = result.putObject("s3_approve_in_dryrun_mode");
                s3.put("message", e1.approve(o.uuid, o.planRevision, null, false).message);
                s3.put("jobsCreated", store.jobs(o.id).size());
            }
        }

        // S4: the same sales order, with its client treated as not mapped yet: the plan creates domain, account and mapping first
        MemStore store4 = new MemStore();
        store4.saveCatalog(vm);
        List<MappingRow> without = new ArrayList<>();
        // the quote condition is dropped here only so that a sales order of a client with no domain yet gets a plan to show
        OrderEngine e4 = engine(halo, cloud, store4, without, "so.status IN (0)");
        e4.poll();
        long so4 = Long.parseLong(System.getProperty("halopsa.dryrun.so4", String.valueOf(soId)));
        OrderRow o4 = store4.findBySo(so4);
        if (o4 != null) {
            String overrides4 = read(new File(d, "overrides-unmapped.json"));
            ObjectNode s4 = result.putObject("s4_client_not_mapped");
            s4.set("before", orderJson(o4));
            if (overrides4 != null) {
                o4 = e4.updatePlan(o4.uuid, o4.planRevision, overrides4, null);
                s4.set("after", orderJson(o4));
            }
        }
        Files.write(new File(d, "provisioning-dryrun.json").toPath(), M.writeValueAsBytes(result));
        System.out.println("DRYRUN-DONE " + new File(d, "provisioning-dryrun.json"));
    }
}
