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

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway;
import org.apache.cloudstack.halopsa.provisioning.exec.EngineDeps;
import org.apache.cloudstack.halopsa.provisioning.exec.EngineSettings;
import org.apache.cloudstack.halopsa.provisioning.exec.MappingAdmin;
import org.apache.cloudstack.halopsa.provisioning.exec.OrderEngine;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderLineRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderState;
import org.apache.cloudstack.halopsa.provisioning.store.OrderStore;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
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
import org.apache.cloudstack.halopsa.spi.SkuKey;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Test doubles for the order engine: a Halo stand-in on the P0 sales order shape, a small in-memory CloudStack, an in-memory store and recorders for every SPI. */
final class ProvTestSupport {
    static final ObjectMapper MAPPER = new ObjectMapper();

    private ProvTestSupport() {
    }

    /** A crash of the management server: an Error so that no catch (RuntimeException) in the engine can swallow it. */
    static class SimulatedCrash extends Error {
        SimulatedCrash(String m) {
            super(m);
        }
    }

    static JsonNode fixture(String name) {
        try (InputStream in = ProvTestSupport.class.getResourceAsStream("/halopsa/fixtures/provisioning/" + name)) {
            return MAPPER.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One sales order line: {@code {lineId, itemId, quantity, name, note}}. */
    static Object[] line(long id, long item, double qty, String name, String note) {
        return new Object[] {id, item, qty, name, note};
    }

    /** The P0 sales order detail with the identity, status and lines replaced. */
    static ObjectNode so(long id, long client, int status, long quote, long changeSeq, Object[]... lines) {
        ObjectNode n = (ObjectNode) fixture("salesorder_detail.json").deepCopy();
        n.put("id", id);
        n.put("client_id", client);
        n.put("status", status);
        n.put("open_status", 12);
        n.put("quotation_id", quote);
        n.put("change_seq", changeSeq);
        n.put("title", "Order " + id);
        JsonNode template = n.get("lines").get(0).deepCopy();
        ArrayNode ls = n.putArray("lines");
        for (Object[] l : lines) {
            ObjectNode x = (ObjectNode) template.deepCopy();
            x.put("id", (Long) l[0]);
            x.put("item_id", (Long) l[1]);
            x.put("item_name", "Item " + l[1]);
            x.put("quantity", (Double) l[2]);
            x.put("name", (String) l[3]);
            x.put("note", (String) l[4]);
            ls.add(x);
        }
        return n;
    }

    static ObjectNode quote(long id, long client, long so, int approvalState) {
        ObjectNode q = MAPPER.createObjectNode();
        q.put("id", id);
        q.put("client_id", client);
        q.put("salesorder_id", so);
        q.put("approvalstate", approvalState);
        q.put("status", 1);
        return q;
    }

    // ------------------------------------------------------------------ Halo

    static class FakeHalo implements HaloClient {
        final Map<Long, ObjectNode> orders = new LinkedHashMap<>();
        final Map<Long, ObjectNode> quotes = new HashMap<>();
        final Map<Long, String> clients = new HashMap<>();
        boolean incomplete;
        int reads;

        @Override
        public JsonNode get(String path, Map<String, String> params, CallClass callClass) {
            return null;
        }

        @Override
        public PagedResult page(String path, Map<String, String> params, String listKey, int pageSize, CallClass callClass) {
            reads++;
            List<JsonNode> rows = new ArrayList<>();
            for (ObjectNode n : orders.values()) {
                ObjectNode r = n.deepCopy();
                r.remove("lines");
                rows.add(r);
            }
            return new PagedResult(rows, incomplete, rows.size());
        }

        @Override
        public JsonNode getById(String type, long id, Map<String, String> params, CallClass callClass) {
            reads++;
            switch (type) {
                case "SalesOrder":
                    return orders.get(id);
                case "Quotation":
                    return quotes.get(id);
                case "Client":
                    if (!clients.containsKey(id)) {
                        return null;
                    }
                    ObjectNode c = MAPPER.createObjectNode();
                    c.put("id", id);
                    c.put("name", clients.get(id));
                    return c;
                default:
                    return null;
            }
        }

        @Override
        public boolean isConfigured() {
            return true;
        }
    }

    // ------------------------------------------------------------------ CloudStack

    static class FakeCloud implements DeployGateway {
        final List<DomainInfo> domains = new ArrayList<>();
        final List<AccountInfo> accounts = new ArrayList<>();
        final List<NetworkInfo> networks = new ArrayList<>();
        final Map<String, VmInfo> vms = new LinkedHashMap<>();
        final Map<String, String> vmKeys = new HashMap<>();
        final Map<Long, JobStatus> jobs = new HashMap<>();
        final Map<Long, String> jobVm = new HashMap<>();
        final Map<String, String> templates = new HashMap<>();
        final Map<String, OfferingInfo> offerings = new HashMap<>();
        final Map<String, List<String>> problems = new HashMap<>();
        final List<String> log = new ArrayList<>();
        final List<String> destroyed = new ArrayList<>();
        final Map<String, Long> limits = new LinkedHashMap<>();
        int deploySubmits;
        int nextId = 100;
        long nextJob = 1;
        /** Throw a crash after this many VM submits have been recorded (0 = never). */
        int crashAfterDeploySubmit;
        /** Throw a crash before the next VM submit records anything. */
        boolean crashBeforeNextSubmit;
        String failNextDeployJob;
        boolean autoComplete;

        FakeCloud() {
            DomainInfo root = new DomainInfo();
            root.id = 1;
            root.uuid = "dom-root";
            root.name = "ROOT";
            root.path = "/";
            domains.add(root);
        }

        DomainInfo addDomain(long id, String name) {
            DomainInfo d = new DomainInfo();
            d.id = id;
            d.uuid = "dom-" + name.toLowerCase();
            d.name = name;
            d.path = "/" + name + "/";
            domains.add(d);
            return d;
        }

        AccountInfo addAccount(long id, String name, long domainId) {
            AccountInfo a = new AccountInfo();
            a.id = id;
            a.uuid = "acc-" + name;
            a.name = name;
            a.domainId = domainId;
            accounts.add(a);
            return a;
        }

        NetworkInfo addNetwork(long id, String name, long accountId) {
            NetworkInfo n = new NetworkInfo();
            n.id = id;
            n.uuid = "net-" + name;
            n.name = name;
            n.accountId = accountId;
            networks.add(n);
            return n;
        }

        VmInfo addVm(String uuid, String name, String state, String key) {
            VmInfo v = new VmInfo();
            v.id = nextId++;
            v.uuid = uuid;
            v.name = name;
            v.state = state;
            v.serviceOfferingUuid = "OFF1";
            v.cpu = 2;
            v.ramMb = 4096;
            vms.put(uuid, v);
            if (key != null) {
                vmKeys.put(key + "#" + uuid, uuid);
            }
            return v;
        }

        /** Finishes every pending job: deploys leave the VM Running, destroys mark it Destroyed. */
        void completeJobs() {
            for (Map.Entry<Long, JobStatus> e : new ArrayList<>(jobs.entrySet())) {
                if (e.getValue().state == JobState.PENDING) {
                    String vmUuid = jobVm.get(e.getKey());
                    VmInfo v = vmUuid == null ? null : vms.get(vmUuid);
                    String fail = failNextDeployJob;
                    if (v != null && "Starting".equals(v.state) && fail != null) {
                        failNextDeployJob = null;
                        v.state = "Error";
                        jobs.put(e.getKey(), new JobStatus(JobState.FAILED, fail, null));
                    } else if (v != null && "Starting".equals(v.state)) {
                        v.state = "Running";
                        jobs.put(e.getKey(), new JobStatus(JobState.SUCCEEDED, null, null));
                    } else if (v != null && "Destroying".equals(v.state)) {
                        v.state = "Destroyed";
                        jobs.put(e.getKey(), new JobStatus(JobState.SUCCEEDED, null, null));
                    } else {
                        jobs.put(e.getKey(), new JobStatus(JobState.SUCCEEDED, null, null));
                    }
                }
            }
        }

        @Override
        public long rootDomainId() {
            return 1;
        }

        @Override
        public Optional<DomainInfo> domainByUuid(String uuid) {
            return domains.stream().filter(d -> d.uuid.equals(uuid)).findFirst();
        }

        @Override
        public Optional<DomainInfo> domainById(long id) {
            return domains.stream().filter(d -> d.id == id).findFirst();
        }

        @Override
        public Optional<DomainInfo> findDomain(String name, Long parent) {
            return domains.stream().filter(d -> d.name.equals(name)).findFirst();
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
            for (AccountInfo a : accounts) {
                if (a.domainId == domainId) {
                    l.add(a);
                }
            }
            return l;
        }

        @Override
        public Optional<String> resolveTemplate(String ref, Long domainId, String zone) {
            return Optional.ofNullable(templates.get(ref));
        }

        @Override
        public Optional<String> resolveDiskOffering(String ref) {
            return "premium".equals(ref) || "D1".equals(ref) ? Optional.of("D1") : Optional.empty();
        }

        @Override
        public Optional<String> resolveNetwork(String ref, Owner owner, String zone) {
            return networks.stream().filter(n -> n.name.equals(ref) || n.uuid.equals(ref)).map(n -> n.uuid).findFirst();
        }

        @Override
        public Optional<NetworkInfo> defaultNetwork(Owner owner, String zone) {
            List<NetworkInfo> mine = new ArrayList<>();
            for (NetworkInfo n : networks) {
                if (owner.accountId != null && n.accountId == owner.accountId) {
                    mine.add(n);
                }
            }
            return mine.size() == 1 ? Optional.of(mine.get(0)) : Optional.empty();
        }

        @Override
        public Optional<NetworkInfo> findNetwork(String name, long accountId) {
            return networks.stream().filter(n -> n.name.equals(name) && n.accountId == accountId).findFirst();
        }

        @Override
        public OfferingInfo serviceOffering(String uuid) {
            return offerings.get(uuid);
        }

        @Override
        public List<String> validateCatalog(CatalogItem item) {
            return new ArrayList<>();
        }

        @Override
        public List<String> validateVm(Owner owner, VmSpec spec) {
            return new ArrayList<>(problems.getOrDefault("vm:" + spec.name, new ArrayList<>()));
        }

        @Override
        public List<String> validateNetwork(Owner owner, NetSpec spec) {
            return new ArrayList<>();
        }

        @Override
        public List<String> validateHeadroom(Owner owner, Totals totals, String zone) {
            return new ArrayList<>(problems.getOrDefault("headroom", new ArrayList<>()));
        }

        @Override
        public DomainInfo createDomain(String name, Long parent) {
            log.add("createDomain " + name);
            return addDomain(nextId++, name);
        }

        @Override
        public AccountInfo createAccount(String name, long domainId) {
            log.add("createAccount " + name);
            return addAccount(nextId++, name, domainId);
        }

        @Override
        public void setLimit(AccountInfo account, int resourceType, long max) {
            limits.put(account.name + ":" + resourceType, max);
        }

        @Override
        public Optional<VmInfo> findVmByOrderKey(String key) {
            VmInfo best = null;
            for (Map.Entry<String, String> e : vmKeys.entrySet()) {
                if (e.getKey().startsWith(key + "#")) {
                    VmInfo v = vms.get(e.getValue());
                    if (best == null || best.isGone() && !v.isGone() || best.isGone() == v.isGone() && v.id > best.id) {
                        best = v;
                    }
                }
            }
            return Optional.ofNullable(best);
        }

        @Override
        public Optional<VmInfo> vmByUuid(String uuid) {
            return Optional.ofNullable(vms.get(uuid));
        }

        @Override
        public Submitted submitDeployVm(VmSpec spec, Owner owner, VmInfo existing) {
            if (existing != null) {
                throw new IllegalStateException("VM " + existing.uuid + " (" + existing.state + ") from an earlier attempt carries this order key and never started");
            }
            if (crashBeforeNextSubmit) {
                crashBeforeNextSubmit = false;
                throw new SimulatedCrash("before submit");
            }
            deploySubmits++;
            String uuid = "vm-" + UUID.randomUUID().toString().substring(0, 8);
            VmInfo v = addVm(uuid, spec.name, "Starting", spec.orderKey);
            long job = nextJob++;
            jobs.put(job, new JobStatus(JobState.PENDING, null, null));
            jobVm.put(job, uuid);
            log.add("deploy " + spec.name + " account=" + owner.accountName + " network=" + spec.networkUuid + " key=" + spec.orderKey);
            if (crashAfterDeploySubmit > 0 && deploySubmits == crashAfterDeploySubmit) {
                crashAfterDeploySubmit = 0;
                throw new SimulatedCrash("after submit");
            }
            Submitted s = new Submitted();
            s.jobId = job;
            s.resultUuid = v.uuid;
            if (autoComplete) {
                completeJobs();
            }
            return s;
        }

        @Override
        public Submitted submitNetwork(NetSpec spec, Owner owner) {
            log.add("network " + spec.name + " account=" + owner.accountName);
            NetworkInfo n = addNetwork(nextId++, spec.name, owner.accountId);
            Submitted s = new Submitted();
            s.resultUuid = n.uuid;
            return s;
        }

        @Override
        public JobStatus jobStatus(long jobId) {
            return jobs.getOrDefault(jobId, new JobStatus(JobState.FAILED, "unknown job", null));
        }

        @Override
        public Submitted submitDestroyVm(VmInfo vm) {
            destroyed.add(vm.uuid);
            vm.state = "Destroying";
            long job = nextJob++;
            jobs.put(job, new JobStatus(JobState.PENDING, null, null));
            jobVm.put(job, vm.uuid);
            Submitted s = new Submitted();
            s.jobId = job;
            return s;
        }

        @Override
        public boolean deleteNetwork(String uuid) {
            return networks.removeIf(n -> n.uuid.equals(uuid));
        }
    }

    // ------------------------------------------------------------------ store

    static class MemStore implements OrderStore {
        final Map<Long, CatalogItem> catalog = new LinkedHashMap<>();
        final Map<Long, OrderRow> orders = new LinkedHashMap<>();
        final Map<Long, List<OrderLineRow>> lines = new HashMap<>();
        final Map<Long, List<DeployJob>> jobs = new HashMap<>();
        long ids = 1;

        @Override
        public List<CatalogItem> catalog() {
            return new ArrayList<>(catalog.values());
        }

        @Override
        public CatalogItem catalogByUuid(String uuid) {
            return catalog.values().stream().filter(c -> c.uuid.equals(uuid)).findFirst().orElse(null);
        }

        @Override
        public CatalogItem saveCatalog(CatalogItem c) {
            if (c.id == 0) {
                c.id = ids++;
                c.uuid = UUID.randomUUID().toString();
            }
            catalog.put(c.id, c);
            return c;
        }

        @Override
        public boolean deleteCatalog(long id) {
            return catalog.remove(id) != null;
        }

        @Override
        public boolean catalogInUse(long id) {
            return false;
        }

        /** A copy, as a database read would give: callers must save to change anything. */
        private static OrderRow copy(OrderRow o) {
            if (o == null) {
                return null;
            }
            OrderRow c = new OrderRow();
            c.id = o.id;
            c.uuid = o.uuid;
            c.soId = o.soId;
            c.quoteId = o.quoteId;
            c.clientId = o.clientId;
            c.changeSeq = o.changeSeq;
            c.lastUpdate = o.lastUpdate;
            c.mappingId = o.mappingId;
            c.state = o.state;
            c.statusNote = o.statusNote;
            c.planJson = o.planJson;
            c.planRevision = o.planRevision;
            c.needsInputJson = o.needsInputJson;
            c.overridesJson = o.overridesJson;
            c.approvedBy = o.approvedBy;
            c.approved = o.approved;
            c.approvedAt = o.approvedAt;
            c.ticketLinkId = o.ticketLinkId;
            c.haloTicketId = o.haloTicketId;
            c.failureReason = o.failureReason;
            c.created = o.created;
            c.updated = o.updated;
            return c;
        }

        @Override
        public OrderRow findBySo(long soId) {
            return orders.values().stream().filter(o -> o.soId == soId).findFirst().map(MemStore::copy).orElse(null);
        }

        @Override
        public OrderRow findByUuid(String uuid) {
            return orders.values().stream().filter(o -> o.uuid.equals(uuid)).findFirst().map(MemStore::copy).orElse(null);
        }

        @Override
        public OrderRow findById(long id) {
            return copy(orders.get(id));
        }

        @Override
        public List<OrderRow> all() {
            List<OrderRow> l = new ArrayList<>();
            for (OrderRow o : orders.values()) {
                l.add(copy(o));
            }
            return l;
        }

        @Override
        public List<OrderRow> inStates(OrderState... states) {
            List<OrderRow> l = new ArrayList<>();
            for (OrderRow o : orders.values()) {
                for (OrderState s : states) {
                    if (o.state == s) {
                        l.add(copy(o));
                    }
                }
            }
            return l;
        }

        @Override
        public OrderRow create(OrderRow o) {
            OrderRow c = copy(o);
            c.id = ids++;
            c.uuid = UUID.randomUUID().toString();
            c.created = Instant.now();
            c.updated = c.created;
            orders.put(c.id, c);
            return copy(c);
        }

        @Override
        public boolean savePlan(OrderRow o, OrderState expected) {
            OrderRow s = orders.get(o.id);
            if (s.state != expected) {
                return false;
            }
            s.quoteId = o.quoteId;
            s.clientId = o.clientId;
            s.changeSeq = o.changeSeq;
            s.lastUpdate = o.lastUpdate;
            s.mappingId = o.mappingId;
            s.statusNote = o.statusNote;
            s.planJson = o.planJson;
            s.planRevision = o.planRevision;
            s.needsInputJson = o.needsInputJson;
            return true;
        }

        @Override
        public boolean transition(long orderId, OrderState from, OrderState to, String note, String failureReason) {
            if (!from.canMoveTo(to)) {
                throw new IllegalStateException("Illegal order move " + from + " to " + to);
            }
            OrderRow s = orders.get(orderId);
            if (s.state != from) {
                return false;
            }
            s.state = to;
            if (note != null) {
                s.statusNote = note;
            }
            s.failureReason = to == OrderState.FAILED ? failureReason : null;
            return true;
        }

        @Override
        public void saveApproval(long orderId, Long userId, boolean approved) {
            OrderRow s = orders.get(orderId);
            s.approved = approved;
            s.approvedBy = userId;
            s.approvedAt = approved ? Instant.now() : null;
        }

        @Override
        public void saveTicket(long orderId, Long linkId, Long haloTicketId) {
            OrderRow s = orders.get(orderId);
            s.ticketLinkId = linkId;
            s.haloTicketId = haloTicketId;
        }

        @Override
        public void saveChangeSeq(long orderId, Long changeSeq, Instant lastUpdate) {
            OrderRow s = orders.get(orderId);
            s.changeSeq = changeSeq;
            s.lastUpdate = lastUpdate;
        }

        @Override
        public void saveOverrides(long orderId, String overridesJson) {
            orders.get(orderId).overridesJson = overridesJson;
        }

        @Override
        public Map<String, Long> countByState() {
            Map<String, Long> m = new LinkedHashMap<>();
            for (OrderRow o : orders.values()) {
                m.merge(o.state.db(), 1L, Long::sum);
            }
            return m;
        }

        @Override
        public List<OrderLineRow> lines(long orderId) {
            return new ArrayList<>(lines.getOrDefault(orderId, new ArrayList<>()));
        }

        @Override
        public void replaceLines(long orderId, List<OrderLineRow> l) {
            List<OrderLineRow> copy = new ArrayList<>();
            for (OrderLineRow x : l) {
                x.orderId = orderId;
                x.id = ids++;
                copy.add(x);
            }
            lines.put(orderId, copy);
        }

        /** Rows are shared with the engine only through saveJob, like a database. */
        private static DeployJob copy(DeployJob j) {
            DeployJob c = new DeployJob();
            c.id = j.id;
            c.uuid = j.uuid;
            c.orderId = j.orderId;
            c.orderLineId = j.orderLineId;
            c.seq = j.seq;
            c.step = j.step;
            c.naturalKey = j.naturalKey;
            c.paramsJson = j.paramsJson;
            c.state = j.state;
            c.asyncJobId = j.asyncJobId;
            c.resultType = j.resultType;
            c.resultUuid = j.resultUuid;
            c.attempts = j.attempts;
            c.error = j.error;
            c.started = j.started;
            c.finished = j.finished;
            return c;
        }

        @Override
        public List<DeployJob> jobs(long orderId) {
            List<DeployJob> out = new ArrayList<>();
            List<DeployJob> l = new ArrayList<>(jobs.getOrDefault(orderId, new ArrayList<>()));
            l.sort((a, b) -> a.seq != b.seq ? Integer.compare(a.seq, b.seq) : Long.compare(a.id, b.id));
            for (DeployJob j : l) {
                out.add(copy(j));
            }
            return out;
        }

        @Override
        public DeployJob jobByUuid(String uuid) {
            for (List<DeployJob> l : jobs.values()) {
                for (DeployJob j : l) {
                    if (j.uuid.equals(uuid)) {
                        return copy(j);
                    }
                }
            }
            return null;
        }

        @Override
        public void insertJobs(long orderId, List<DeployJob> add) {
            List<DeployJob> l = jobs.computeIfAbsent(orderId, k -> new ArrayList<>());
            for (DeployJob j : add) {
                boolean there = false;
                for (DeployJob x : l) {
                    there |= x.naturalKey.equals(j.naturalKey);
                }
                if (!there) {
                    DeployJob c = copy(j);
                    c.id = ids++;
                    c.uuid = UUID.randomUUID().toString();
                    c.orderId = orderId;
                    c.state = DeployJob.PENDING;
                    l.add(c);
                }
            }
        }

        @Override
        public void saveJob(DeployJob j) {
            List<DeployJob> l = jobs.get(j.orderId);
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).id == j.id) {
                    l.set(i, copy(j));
                    return;
                }
            }
            throw new IllegalStateException("no job " + j.id);
        }
    }

    // ------------------------------------------------------------------ recorders

    static class Recorders {
        final List<String> history = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final List<String> alerts = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final List<String> resolved = new ArrayList<>();
        final List<String> dirty = new ArrayList<>();
        final List<String> ensured = new ArrayList<>();
        final List<HaloWriteIntent> writes = new ArrayList<>();
        final Map<String, Double> gauges = new HashMap<>();
        OutboxState writeState = OutboxState.dry_run;
        boolean assetsAvailable = true;
        boolean ticketsAvailable = true;

        final HistoryService historySvc = new HistoryService() {
            @Override
            public void record(ResourceRef resource, Feature feature, String eventType, String description, Long userId, Long outboxId) {
                history.add(eventType + ": " + description);
            }

            @Override
            public void record(String resourceType, String resourceKey, Feature feature, String eventType, String description, Long userId, Long outboxId) {
                history.add(eventType + ": " + description);
            }
        };

        final HaloAlerts alertSvc = (key, state, subject, body) -> alerts.add(key + " " + state + " " + subject);

        final HaloMetrics metricSvc = new HaloMetrics() {
            @Override
            public void counter(String name, double increment, String... labels) {
                gauges.merge(name, increment, Double::sum);
            }

            @Override
            public void gauge(String name, double value, String... labels) {
                gauges.put(name + (labels.length > 1 ? "{" + labels[1] + "}" : ""), value);
            }
        };

        final TicketLinks ticketSvc = new TicketLinks() {
            @Override
            public TicketRef openOrCorrelate(TicketIntent intent) {
                notes.add(intent.getSummary() + " | " + intent.getDetails());
                return ticketsAvailable ? new TicketRef(7, 700L) : new TicketRef(0, null);
            }

            @Override
            public void addNote(TicketRef ref, String note, boolean publicNote) {
                notes.add(note);
            }

            @Override
            public void resolve(TicketRef ref, String reason) {
                resolved.add(reason);
            }
        };

        final AssetLinks assetSvc = new AssetLinks() {
            @Override
            public Optional<Long> haloAssetId(ResourceRef ref) {
                return Optional.empty();
            }

            @Override
            public void markDirty(ResourceRef ref, String reason) {
                dirty.add(ref.getUuid() + ": " + reason);
            }

            @Override
            public HaloWriteResult ensureAsset(ResourceRef ref) {
                ensured.add(ref.getUuid());
                return new HaloWriteResult(1, "u", OutboxState.verified, 5000L + ensured.size(), "ok");
            }

            @Override
            public boolean isDefault() {
                return !assetsAvailable;
            }
        };

        final BillingQuantities billingSvc = new BillingQuantities() {
            @Override
            public Map<SkuKey, BigDecimal> currentQuantities(long haloClientId) {
                Map<SkuKey, BigDecimal> m = new HashMap<>();
                m.put(new SkuKey(1, 565), new BigDecimal(10));
                return m;
            }
        };
    }

    static class FakeMappings implements CustomerMappingService {
        final List<MappingRow> rows = new ArrayList<>();
        long ids = 1;

        MappingRow add(long client, long domainId, String domainUuid) {
            MappingRow r = new MappingRow().setId(ids++).setUuid("m" + ids).setScope(Scope.DOMAIN).setDomainId(domainId).setDomainUuid(domainUuid).setHaloClientId(client)
                    .setServiceClass(ServiceClass.CUSTOMER).setBillable(true).setValidFrom(Instant.parse("2026-01-01T00:00:00Z"));
            rows.add(r);
            return r;
        }

        @Override
        public Optional<Resolution> resolve(ResourceRef ref, Instant at) {
            for (MappingRow r : rows) {
                if (r.getScope() == Scope.DOMAIN && r.getDomainId() != null && r.getDomainId() == ref.getDomainId()) {
                    return Optional.of(new Resolution(r));
                }
            }
            return Optional.empty();
        }

        @Override
        public List<Optional<Resolution>> resolveDays(ResourceRef ref, java.time.LocalDate from, java.time.LocalDate to) {
            return new ArrayList<>();
        }

        @Override
        public List<MappingRow> forClient(long haloClientId, Instant at) {
            List<MappingRow> l = new ArrayList<>();
            for (MappingRow r : rows) {
                if (r.getHaloClientId() == haloClientId) {
                    l.add(r);
                }
            }
            return l;
        }

        @Override
        public java.util.Set<Long> clientsForDomain(long domainId, Instant at) {
            return new java.util.HashSet<>();
        }
    }

    static class Settings implements EngineSettings {
        Mode mode = Mode.LIVE;
        boolean requireApproval = true;
        String rule = "quote.approvalstate=2 AND so.status IN (0)";
        boolean soWriteback;
        int timeout = 1800;
        int headroom = -1;
        int maxPerLine = 20;

        @Override
        public Mode executionMode() {
            return mode;
        }

        @Override
        public boolean requireApproval() {
            return requireApproval;
        }

        @Override
        public String approvalRule() {
            return rule;
        }

        @Override
        public boolean soStatusWriteback() {
            return soWriteback;
        }

        @Override
        public long soStatusInProgress() {
            return 4;
        }

        @Override
        public long soStatusReady() {
            return 7;
        }

        @Override
        public int jobTimeoutSeconds() {
            return timeout;
        }

        @Override
        public int limitsHeadroomPercent() {
            return headroom;
        }

        @Override
        public int maxPerLine() {
            return maxPerLine;
        }

        @Override
        public Map<Long, String> componentItems() {
            Map<Long, String> m = new HashMap<>();
            m.put(565L, "vcpu");
            m.put(566L, "ramgb");
            return m;
        }

        @Override
        public Long defaultParentDomainId() {
            return null;
        }
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");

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
            return now;
        }
    }

    /** Everything wired the way the manager wires it, over state that survives a "restart" ({@link #restart()}). */
    static class Rig {
        final FakeHalo halo = new FakeHalo();
        final FakeCloud cloud = new FakeCloud();
        final MemStore store = new MemStore();
        final FakeMappings mappings = new FakeMappings();
        final Recorders rec = new Recorders();
        final Settings settings = new Settings();
        final MutableClock clock = new MutableClock();
        OrderEngine engine;
        /** Every rig of the running test, so the naming rule can be checked after it (OrderEngineTest). */
        static final List<Rig> ALL = new ArrayList<>();

        Rig() {
            ALL.add(this);
            cloud.templates.put("Ubuntu", "T1");
            OrderEngineOffering.fixed(cloud, "OFF1", "Small", 2, 4096);
            cloud.addDomain(10, "Acme");
            cloud.addAccount(20, "acme", 10);
            cloud.addNetwork(30, "acme-lan", 20);
            mappings.add(3149, 10, "dom-acme");
            halo.clients.put(3149L, "Acme Pty Ltd");
            halo.clients.put(5000L, "Brand New Pty Ltd");
            CatalogItem vm = new CatalogItem();
            vm.haloItemId = 900;
            vm.kind = CatalogItem.VM;
            vm.zoneUuid = "Z1";
            vm.serviceOfferingUuid = "OFF1";
            vm.diskOfferingUuid = "D1";
            store.saveCatalog(vm);
            CatalogItem net = new CatalogItem();
            net.haloItemId = 901;
            net.kind = CatalogItem.NETWORK;
            net.zoneUuid = "Z1";
            net.networkOfferingUuid = "NO1";
            store.saveCatalog(net);
            restart();
        }

        /** A new engine over the same store, cloud and Halo, as after a management server restart. */
        OrderEngine restart() {
            MappingAdmin admin = new MappingAdmin() {
                @Override
                public boolean isMapped(long domainId, long clientId) {
                    for (MappingRow r : mappings.rows) {
                        if (r.getHaloClientId() == clientId && r.getDomainId() != null && r.getDomainId() == domainId) {
                            return true;
                        }
                    }
                    return false;
                }

                @Override
                public void mapDomain(String domainUuid, long clientId) {
                    mappings.add(clientId, cloud.domainByUuid(domainUuid).get().id, domainUuid);
                }
            };
            Supplier<TicketLinks> t = () -> rec.ticketSvc;
            Supplier<AssetLinks> a = () -> rec.assetSvc;
            Supplier<BillingQuantities> b = () -> rec.billingSvc;
            HaloWriter writer = intent -> {
                rec.writes.add(intent);
                if (intent.getReconciler() != null) {
                    intent.getReconciler().before(halo);
                }
                return new HaloWriteResult(rec.writeState == OutboxState.rejected ? 0 : 9, "w", rec.writeState, null, rec.writeState.name());
            };
            EngineDeps deps = new EngineDeps(halo, writer, mappings, rec.historySvc, rec.alertSvc, rec.metricSvc, t, a, b, store, cloud, admin,
                    (type, description, userId) -> rec.events.add(type + ": " + description), settings, clock);
            engine = new OrderEngine(deps);
            return engine;
        }

        /** A sales order for client 3149 with two VMs named web-1, web-2 and a vCPU component line, approved by quote 50. */
        void standardOrder() {
            halo.orders.put(100L, so(100, 3149, 0, 50, 1,
                    line(1, 900, 2, "Cloud server", "name=web template=Ubuntu disk=100:premium"), line(2, 565, 4, "vCPU", ""), line(3, 700, 1, "Switch", "")));
            halo.quotes.put(50L, quote(50, 3149, 100, 2));
        }

        OrderRow order() {
            return store.findBySo(100);
        }

        /** Runs executor ticks until nothing is pending, finishing CloudStack jobs between ticks. */
        void run(int max) {
            for (int i = 0; i < max; i++) {
                engine.advanceAll();
                cloud.completeJobs();
            }
        }
    }

    /** Offering helper kept apart so the Rig reads simply. */
    static final class OrderEngineOffering {
        private OrderEngineOffering() {
        }

        static void fixed(FakeCloud c, String uuid, String name, int cpu, int ramMb) {
            DeployGateway.OfferingInfo o = new DeployGateway.OfferingInfo();
            o.uuid = uuid;
            o.name = name;
            o.cpu = cpu;
            o.ramMb = ramMb;
            c.offerings.put(uuid, o);
        }
    }
}
