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
package org.apache.cloudstack.halopsa.provisioning.plan;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.AccountInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.DomainInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.NetSpec;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.OfferingInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.Owner;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.Totals;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.VmSpec;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderLineRow;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan.ClientTarget;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Turns a sales order into a deploy plan (DESIGN 9.2): maps lines through the catalogue, picks or creates the customer's domain and account, parses the
 * per-VM {@code key=value} parameters, validates against CloudStack, and lays out the idempotent steps. Pure apart from reads through {@link DeployGateway}
 * and {@link CustomerMappingService}; it never creates anything.
 */
public class OrderPlanner {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern IPV4 = Pattern.compile("^(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}$");

    public static final int SEQ_SO_START = 5;
    public static final int SEQ_DOMAIN = 10;
    public static final int SEQ_ACCOUNT = 20;
    public static final int SEQ_MAPPING = 30;
    public static final int SEQ_LIMITS = 40;
    public static final int SEQ_NETWORK = 100;
    public static final int SEQ_VM = 200;
    public static final int SEQ_ASSET = 300;
    public static final int SEQ_TICKET = 900;
    public static final int SEQ_SO_READY = 950;

    private final DeployGateway gw;
    private final CustomerMappingService mappings;
    private final Clock clock;

    public OrderPlanner(DeployGateway gw, CustomerMappingService mappings, Clock clock) {
        this.gw = gw;
        this.mappings = mappings;
        this.clock = clock;
    }

    public static String key(long soId, String suffix) {
        return "so:" + soId + ":" + suffix;
    }

    /** CamelCase alphanumerics of a Halo client name: {@code Acme Pty Ltd} becomes {@code AcmePtyLtd}. */
    public static String camel(String name) {
        if (name == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String w : name.split("[^A-Za-z0-9]+")) {
            if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return sb.toString();
    }

    private static final class VmWork {
        private final SoView.Line line;
        private final CatalogItem item;
        private final Map<String, String> params;

        VmWork(SoView.Line line, CatalogItem item, Map<String, String> params) {
            this.line = line;
            this.item = item;
            this.params = params;
        }
    }

    public PlanResult plan(SoView so, String clientName, Map<Long, CatalogItem> catalog, Overrides ov, PlannerConfig cfg) {
        PlanResult r = new PlanResult();
        OrderPlan p = r.plan;
        p.salesOrderId = so.id;
        p.haloClientId = so.clientId;
        p.clientName = clientName;
        List<VmWork> vms = new ArrayList<>();
        List<VmWork> nets = new ArrayList<>();

        for (SoView.Line l : so.lines) {
            OrderLineRow row = new OrderLineRow();
            row.haloLineId = l.id;
            row.haloItemId = l.itemId;
            row.itemName = l.itemName;
            row.quantity = l.quantity;
            row.description = ((l.name == null ? "" : l.name) + (l.note == null || l.note.isEmpty() ? "" : "\n" + l.note));
            CatalogItem ci = l.itemId == null ? null : catalog.get(l.itemId);
            if (ci != null && ci.enabled) {
                row.catalogId = ci.id;
                Map<String, String> params = new LinkedHashMap<>(ci.defaults);
                params.putAll(LineParams.parse(l.name, l.note));
                params.putAll(ov.forLine(l.id));
                row.paramsJson = json(params);
                if (ci.isAutomated()) {
                    row.state = OrderLineRow.MAPPED;
                    (CatalogItem.VM.equals(ci.kind) ? vms : nets).add(new VmWork(l, ci, params));
                    for (String k : params.keySet()) {
                        if (!LineParams.KNOWN.contains(k)) {
                            p.warnings.add("line " + l.id + ": unknown parameter '" + k + "' is ignored");
                        }
                    }
                } else {
                    row.state = OrderLineRow.BILLING_ONLY;
                    p.warnings.add("line " + l.id + " (" + l.itemName + "): catalogue kind '" + ci.kind + "' is not provisioned automatically in v1; set it up by hand");
                }
            } else if (l.itemId != null && cfg.componentItems.containsKey(l.itemId)) {
                row.state = OrderLineRow.BILLING_ONLY;
            } else {
                row.state = OrderLineRow.UNMAPPED;
            }
            r.lines.add(row);
        }

        Instant now = clock.instant();
        Owner owner = resolveTarget(so, clientName, ov, p, r.needsInput, now);
        boolean ownerOk = owner != null;
        Owner val = ownerOk ? owner : new Owner();

        // networks, then VMs
        int seq = SEQ_NETWORK;
        Set<String> names = new HashSet<>();
        List<String> netKeys = new ArrayList<>();
        Map<String, Totals> byZone = new LinkedHashMap<>();
        for (VmWork w : nets) {
            int n = count(w, cfg, r);
            if (n < 0) {
                continue;
            }
            for (int i = 1; i <= n; i++) {
                String field = "lines." + w.line.id;
                String base = w.params.get("name");
                if (base == null || base.isEmpty()) {
                    r.needsInput.add(new NeedsInput(field + ".name", "network name for line " + w.line.id + " (" + w.line.itemName + ")"));
                    break;
                }
                NetSpec s = new NetSpec();
                s.orderKey = key(so.id, "line:" + w.line.id + ":net:" + i);
                s.name = n > 1 ? base + "-" + i : base;
                s.zoneUuid = w.item.zoneUuid;
                s.networkOfferingUuid = w.item.networkOfferingUuid;
                s.gateway = w.params.get("gateway");
                s.netmask = w.params.get("netmask");
                if (s.zoneUuid == null || s.networkOfferingUuid == null) {
                    p.problems.add("catalogue item " + w.item.haloItemId + " needs a zone and a network offering");
                    continue;
                }
                p.problems.addAll(gw.validateNetwork(val, s));
                PlanStep st = new PlanStep(seq++, DeployJob.CREATE_NETWORK, s.orderKey, w.line.id, "create network " + s.name)
                        .with("name", s.name).with("zoneUuid", s.zoneUuid).with("networkOfferingUuid", s.networkOfferingUuid).with("gateway", s.gateway).with("netmask", s.netmask);
                p.steps.add(st);
                netKeys.add(s.orderKey);
                byZone.computeIfAbsent(s.zoneUuid, z -> new Totals()).networks++;
            }
        }
        seq = SEQ_VM;
        int assetSeq = SEQ_ASSET;
        long plannedCpu = 0;
        long plannedRamMb = 0;
        List<PlanStep> assets = new ArrayList<>();
        for (VmWork w : vms) {
            int n = count(w, cfg, r);
            if (n < 0) {
                continue;
            }
            String field = "lines." + w.line.id;
            String base = w.params.get("name");
            if (base == null || base.isEmpty()) {
                r.needsInput.add(new NeedsInput(field + ".name", "VM name for line " + w.line.id + " (" + w.line.itemName + ")"));
                continue;
            }
            String tplRef = firstNonEmpty(w.params.get("template"), w.item.templateUuid);
            if (tplRef == null) {
                r.needsInput.add(new NeedsInput(field + ".template", "template for line " + w.line.id + " (" + w.line.itemName + ")"));
                continue;
            }
            if (w.item.zoneUuid == null || w.item.serviceOfferingUuid == null) {
                p.problems.add("catalogue item " + w.item.haloItemId + " needs a zone and a service offering");
                continue;
            }
            Optional<String> tpl = gw.resolveTemplate(tplRef, val.domainId, w.item.zoneUuid);
            if (!tpl.isPresent()) {
                p.problems.add("line " + w.line.id + ": template '" + tplRef + "' was not found or is not usable in the zone");
                continue;
            }
            OfferingInfo off = gw.serviceOffering(w.item.serviceOfferingUuid);
            if (off == null) {
                p.problems.add("line " + w.line.id + ": service offering " + w.item.serviceOfferingUuid + " does not exist");
                continue;
            }
            Integer cpu = null;
            Integer ramMb = null;
            if (w.params.containsKey("vcpu") || w.params.containsKey("ramgb")) {
                if (!off.custom) {
                    p.warnings.add("line " + w.line.id + ": vcpu/ramgb are ignored because offering " + off.name + " has a fixed size");
                } else {
                    try {
                        cpu = w.params.containsKey("vcpu") ? Integer.valueOf(Integer.parseInt(w.params.get("vcpu"))) : null;
                        ramMb = w.params.containsKey("ramgb") ? Integer.valueOf((int) Math.round(Double.parseDouble(w.params.get("ramgb")) * 1024)) : null;
                    } catch (NumberFormatException e) {
                        p.problems.add("line " + w.line.id + ": vcpu must be a whole number and ramgb a number");
                        continue;
                    }
                }
            }
            if (off.custom && (cpu == null || ramMb == null)) {
                r.needsInput.add(new NeedsInput(field + ".vcpu", "offering " + off.name + " is custom: give vcpu= and ramgb="));
                continue;
            }
            int effCpu = cpu != null ? cpu : off.cpu;
            int effRamMb = ramMb != null ? ramMb : off.ramMb;
            Long diskGb = null;
            String diskOff = null;
            if (w.params.containsKey("disk")) {
                try {
                    String[] d = LineParams.disk(w.params.get("disk"));
                    diskGb = Long.valueOf(d[0]);
                    String ref = firstNonEmpty(d[1], w.item.diskOfferingUuid);
                    Optional<String> o = ref == null ? Optional.empty() : gw.resolveDiskOffering(ref);
                    if (!o.isPresent()) {
                        p.problems.add("line " + w.line.id + ": no disk offering for disk=" + w.params.get("disk") + (ref == null ? " (the catalogue item has none)" : " ('" + ref + "' not found)"));
                        continue;
                    }
                    diskOff = o.get();
                } catch (IllegalArgumentException e) {
                    p.problems.add("line " + w.line.id + ": " + e.getMessage());
                    continue;
                }
            }
            String ip = w.params.get("ip");
            if (ip != null && !IPV4.matcher(ip).matches()) {
                p.problems.add("line " + w.line.id + ": ip=" + ip + " is not an IPv4 address");
                continue;
            }
            if (ip != null && n > 1) {
                p.problems.add("line " + w.line.id + ": ip= cannot be used with quantity " + n);
                continue;
            }
            String netUuid = null;
            String netName = null;
            String netFrom = null;
            if (w.params.get("network") != null) {
                Optional<String> nu = gw.resolveNetwork(w.params.get("network"), val, w.item.zoneUuid);
                if (nu.isPresent()) {
                    netUuid = nu.get();
                } else if (netKeys.size() == 1 && planNetworkNamed(p, w.params.get("network"))) {
                    netFrom = netKeys.get(0);
                } else {
                    p.problems.add("line " + w.line.id + ": network '" + w.params.get("network") + "' was not found for the customer");
                    continue;
                }
            } else if (netKeys.size() == 1) {
                netFrom = netKeys.get(0);
            } else if (netKeys.size() > 1) {
                r.needsInput.add(new NeedsInput(field + ".network", "the order creates several networks: say which one line " + w.line.id + " uses"));
                continue;
            } else {
                Optional<DeployGateway.NetworkInfo> dn = ownerOk && owner.accountId != null ? gw.defaultNetwork(val, w.item.zoneUuid) : Optional.empty();
                if (dn.isPresent()) {
                    netUuid = dn.get().uuid;
                    netName = dn.get().name;
                } else {
                    r.needsInput.add(new NeedsInput(field + ".network", "network for line " + w.line.id + " (the customer has no single default network and the order creates none)"));
                    continue;
                }
            }
            for (int i = 1; i <= n; i++) {
                VmSpec s = new VmSpec();
                s.orderKey = key(so.id, "line:" + w.line.id + ":vm:" + i);
                s.name = n > 1 ? base + "-" + i : base;
                if (!names.add(s.name.toLowerCase())) {
                    p.problems.add("VM name " + s.name + " appears twice in the order");
                }
                s.zoneUuid = w.item.zoneUuid;
                s.serviceOfferingUuid = w.item.serviceOfferingUuid;
                s.templateUuid = tpl.get();
                s.diskOfferingUuid = diskOff;
                s.diskGb = diskGb;
                s.networkUuid = netUuid;
                s.networkName = netName;
                s.ip = ip;
                s.cpu = cpu;
                s.ramMb = ramMb;
                p.problems.addAll(gw.validateVm(val, s));
                PlanStep st = new PlanStep(seq++, DeployJob.DEPLOY_VM, s.orderKey, w.line.id, "deploy VM " + s.name + " (" + off.name + ", " + effCpu + " vCPU, " + (effRamMb / 1024.0) + " GB)")
                        .with("name", s.name).with("zoneUuid", s.zoneUuid).with("serviceOfferingUuid", s.serviceOfferingUuid).with("templateUuid", s.templateUuid)
                        .with("diskOfferingUuid", s.diskOfferingUuid).with("diskGb", s.diskGb).with("networkUuid", s.networkUuid).with("networkName", s.networkName)
                        .with("networkFromKey", netFrom).with("ip", s.ip).with("cpu", s.cpu).with("ramMb", s.ramMb);
                p.steps.add(st);
                assets.add(new PlanStep(assetSeq++, DeployJob.ENSURE_ASSET, key(so.id, "asset:" + w.line.id + ":" + i), w.line.id, "ensure the Halo asset of " + s.name).with("vmKey", s.orderKey));
                Totals t = byZone.computeIfAbsent(s.zoneUuid, z -> new Totals());
                t.instances++;
                t.cpu += effCpu;
                t.ramMb += effRamMb;
                t.storageGb += diskGb == null ? 0 : diskGb;
                plannedCpu += effCpu;
                plannedRamMb += effRamMb;
            }
        }
        if (vms.isEmpty() && nets.isEmpty()) {
            p.problems.add("the order has no line that provisions anything");
        }
        for (Map.Entry<String, Totals> e : byZone.entrySet()) {
            p.problems.addAll(gw.validateHeadroom(val, e.getValue(), e.getKey()));
        }
        p.steps.addAll(assets);
        addClientSteps(so, p, cfg, byZone);
        p.steps.add(new PlanStep(SEQ_TICKET, DeployJob.TICKET_NOTE, key(so.id, "ticket:complete"), null, "close the order ticket with the deployed VMs"));
        if (cfg.soStatusWriteback) {
            p.steps.add(new PlanStep(SEQ_SO_START, DeployJob.SO_STATUS, key(so.id, "so_status:inprogress"), null, "set the Halo order to In Progress"));
            p.steps.add(new PlanStep(SEQ_SO_READY, DeployJob.SO_STATUS, key(so.id, "so_status:ready"), null, "set the Halo order to Ready to Invoice"));
        }
        p.steps.sort((a, b) -> Integer.compare(a.seq, b.seq));
        billing(so, p, r.lines, cfg, plannedCpu, plannedRamMb);
        return r;
    }

    private static boolean planNetworkNamed(OrderPlan p, String name) {
        for (PlanStep s : p.steps) {
            if (DeployJob.CREATE_NETWORK.equals(s.step) && name.equalsIgnoreCase(String.valueOf(s.params.get("name")))) {
                return true;
            }
        }
        return false;
    }

    private static String firstNonEmpty(String a, String b) {
        return a != null && !a.isEmpty() ? a : b != null && !b.isEmpty() ? b : null;
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The number of VMs/networks a line asks for, or -1 after recording why not. */
    private int count(VmWork w, PlannerConfig cfg, PlanResult r) {
        BigDecimal q = w.line.quantity;
        if (q == null || q.signum() <= 0 || q.stripTrailingZeros().scale() > 0) {
            r.needsInput.add(new NeedsInput("lines." + w.line.id + ".quantity", "line " + w.line.id + " (" + w.line.itemName + ") has quantity " + q + ": it must be a whole number of VMs"));
            return -1;
        }
        if (q.intValue() > cfg.maxPerLine) {
            r.plan.problems.add("line " + w.line.id + " asks for " + q.intValue() + " at once; the limit is " + cfg.maxPerLine);
            return -1;
        }
        return q.intValue();
    }

    /** Fills {@code p.client} and returns the owner to validate against ({@code null} when still undecided). */
    private Owner resolveTarget(SoView so, String clientName, Overrides ov, OrderPlan p, List<NeedsInput> needs, Instant now) {
        ClientTarget c = p.client;
        Long parent = null;
        if (ov.top.get("parentdomainid") != null) {
            try {
                parent = Long.valueOf(ov.top.get("parentdomainid"));
            } catch (NumberFormatException e) {
                p.problems.add("parentdomainid must be a number");
            }
        }
        // the domain(s) currently mapped to the client
        List<MappingRow> domainRows = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (MappingRow row : mappings.forClient(so.clientId, now)) {
            if (row.getScope() == Scope.DOMAIN && row.getServiceClass() == ServiceClass.CUSTOMER && row.getDomainId() != null && seen.add(row.getDomainId())) {
                domainRows.add(row);
            }
        }
        MappingRow chosen = null;
        String pickUuid = ov.top.get("domainuuid");
        if (pickUuid != null) {
            Optional<DomainInfo> d = gw.domainByUuid(pickUuid);
            if (!d.isPresent()) {
                p.problems.add("domain " + pickUuid + " (domainuuid override) does not exist");
                return null;
            }
            for (MappingRow row : domainRows) {
                if (row.getDomainId() == d.get().id) {
                    chosen = row;
                }
            }
            if (chosen == null) {
                Optional<Resolution> res = mappings.resolve(new ResourceRef("Domain", d.get().uuid, d.get().id, 0), now);
                if (res.isPresent() && res.get().getRow().getScope() == Scope.DOMAIN && res.get().getRow().getDomainId() == d.get().id) {
                    p.problems.add("domain " + d.get().name + " is mapped to Halo client " + res.get().getHaloClientId() + ", not " + so.clientId);
                    return null;
                }
                setDomain(c, d.get());
                c.newClient = false;
                return account(c, so, ov, p, needs);
            }
        } else if (domainRows.size() == 1) {
            chosen = domainRows.get(0);
        } else if (domainRows.size() > 1) {
            StringBuilder sb = new StringBuilder("client " + so.clientId + " is mapped to several domains (");
            for (MappingRow row : domainRows) {
                sb.append(row.getDomainUuid()).append(' ');
            }
            needs.add(new NeedsInput("domainuuid", sb.toString().trim() + "): choose the one for this order"));
            return null;
        }
        if (chosen != null) {
            Optional<DomainInfo> d = gw.domainById(chosen.getDomainId());
            if (!d.isPresent()) {
                p.problems.add("the mapped domain " + chosen.getDomainUuid() + " no longer exists");
                return null;
            }
            setDomain(c, d.get());
            c.mappingId = chosen.getId();
            return account(c, so, ov, p, needs);
        }

        // a client with no domain yet: create domain, account and mapping
        c.newClient = true;
        c.newDomain = true;
        c.newAccount = true;
        String dn = firstNonEmpty(ov.top.get("domainname"), camel(clientName));
        if (dn == null) {
            needs.add(new NeedsInput("domainname", "the Halo client name could not be read: give the domain name to create"));
            return null;
        }
        c.domainName = dn;
        c.accountName = firstNonEmpty(ov.top.get("accountname"), dn);
        c.parentDomainId = parent;
        Optional<DomainInfo> existing = gw.findDomain(dn, parent);
        if (existing.isPresent()) {
            Optional<Resolution> res = mappings.resolve(new ResourceRef("Domain", existing.get().uuid, existing.get().id, 0), now);
            if (res.isPresent() && res.get().getRow().getScope() == Scope.DOMAIN && res.get().getRow().getDomainId() == existing.get().id) {
                needs.add(new NeedsInput("domainname", "domain " + dn + " already exists and is mapped to Halo client " + res.get().getHaloClientId() + ": choose another name"));
                c.newClient = false;
                return null;
            }
            // unmapped and already there: reuse it, map it
            c.newDomain = false;
            c.domainId = existing.get().id;
            c.domainUuid = existing.get().uuid;
            p.warnings.add("domain " + dn + " already exists and is unmapped: the order reuses it and maps it to client " + so.clientId);
            Optional<AccountInfo> a = gw.findAccount(c.accountName, existing.get().id);
            if (a.isPresent()) {
                c.newAccount = false;
                c.accountId = a.get().id;
                c.accountUuid = a.get().uuid;
            }
        }
        Owner o = new Owner();
        o.domainId = c.domainId;
        o.domainUuid = c.domainUuid;
        o.accountId = c.accountId;
        o.accountUuid = c.accountUuid;
        o.accountName = c.accountName;
        return o;
    }

    private static void setDomain(ClientTarget c, DomainInfo d) {
        c.domainId = d.id;
        c.domainUuid = d.uuid;
        c.domainName = d.name;
    }

    private Owner account(ClientTarget c, SoView so, Overrides ov, OrderPlan p, List<NeedsInput> needs) {
        AccountInfo a = null;
        String want = ov.top.get("accountname");
        if (want != null) {
            Optional<AccountInfo> f = gw.findAccount(want, c.domainId);
            if (!f.isPresent()) {
                p.problems.add("account " + want + " does not exist in domain " + c.domainName);
                return null;
            }
            a = f.get();
        } else {
            List<AccountInfo> all = gw.accountsInDomain(c.domainId);
            if (all.size() == 1) {
                a = all.get(0);
            } else if (all.isEmpty()) {
                p.problems.add("domain " + c.domainName + " has no account to deploy into");
                return null;
            } else {
                StringBuilder sb = new StringBuilder();
                for (AccountInfo x : all) {
                    sb.append(x.name).append(' ');
                }
                needs.add(new NeedsInput("accountname", "domain " + c.domainName + " has several accounts (" + sb.toString().trim() + "): choose one"));
                return null;
            }
        }
        c.accountId = a.id;
        c.accountUuid = a.uuid;
        c.accountName = a.name;
        Owner o = new Owner();
        o.domainId = c.domainId;
        o.domainUuid = c.domainUuid;
        o.accountId = a.id;
        o.accountUuid = a.uuid;
        o.accountName = a.name;
        return o;
    }

    private void addClientSteps(SoView so, OrderPlan p, PlannerConfig cfg, Map<String, Totals> byZone) {
        ClientTarget c = p.client;
        if (c.newDomain) {
            p.steps.add(new PlanStep(SEQ_DOMAIN, DeployJob.CREATE_DOMAIN, key(so.id, "domain"), null, "create domain " + c.domainName).with("name", c.domainName).with("parentDomainId", c.parentDomainId));
        }
        if (c.newAccount) {
            p.steps.add(new PlanStep(SEQ_ACCOUNT, DeployJob.CREATE_ACCOUNT, key(so.id, "account"), null, "create account " + c.accountName).with("name", c.accountName));
        }
        if (c.newClient) {
            p.steps.add(new PlanStep(SEQ_MAPPING, DeployJob.CREATE_MAPPING, key(so.id, "mapping"), null, "map the domain to Halo client " + so.clientId + " (customer, billable) from now").with("haloClientId", so.clientId));
        }
        if (c.newAccount && cfg.limitsHeadroomPercent >= 0) {
            int inst = 0;
            int cpu = 0;
            long ram = 0;
            long stor = 0;
            for (Totals t : byZone.values()) {
                inst += t.instances;
                cpu += t.cpu;
                ram += t.ramMb;
                stor += t.storageGb;
            }
            double f = 1 + cfg.limitsHeadroomPercent / 100.0;
            p.steps.add(new PlanStep(SEQ_LIMITS, DeployJob.SET_LIMITS, key(so.id, "limits"), null,
                    "set the new account's limits to the order plus " + cfg.limitsHeadroomPercent + "%").with("instances", (long) Math.ceil(inst * f)).with("cpu", (long) Math.ceil(cpu * f))
                    .with("memoryMb", (long) Math.ceil(ram * f)).with("primaryStorageGb", (long) Math.ceil(stor * f)));
        }
    }

    private void billing(SoView so, OrderPlan p, List<OrderLineRow> lines, PlannerConfig cfg, long plannedCpu, long plannedRamMb) {
        Map<String, BigDecimal> ordered = new LinkedHashMap<>();
        List<Map<String, Object>> impact = new ArrayList<>();
        for (OrderLineRow l : lines) {
            if (l.haloItemId == null || !cfg.componentItems.containsKey(l.haloItemId)) {
                continue;
            }
            String kind = cfg.componentItems.get(l.haloItemId);
            ordered.merge(kind, l.quantity, BigDecimal::add);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("itemId", l.haloItemId);
            m.put("component", kind);
            m.put("ordered", l.quantity);
            BigDecimal cur = cfg.currentQuantities.get(l.haloItemId);
            if (cur != null) {
                m.put("currentBilled", cur);
                m.put("afterOrder", cur.add(l.quantity));
            }
            impact.add(m);
        }
        Map<String, Object> cmp = new LinkedHashMap<>();
        cmp.put("plannedVcpu", plannedCpu);
        cmp.put("plannedRamGb", plannedRamMb / 1024.0);
        BigDecimal vcpu = ordered.get("vcpu");
        BigDecimal ram = ordered.get("ramgb");
        if (vcpu != null && vcpu.compareTo(BigDecimal.valueOf(plannedCpu)) != 0) {
            p.warnings.add("the order bills " + vcpu.stripTrailingZeros().toPlainString() + " vCPU but the plan deploys " + plannedCpu);
        }
        if (ram != null && ram.compareTo(BigDecimal.valueOf(plannedRamMb / 1024.0)) != 0) {
            p.warnings.add("the order bills " + ram.stripTrailingZeros().toPlainString() + " GB RAM but the plan deploys " + plannedRamMb / 1024.0);
        }
        cmp.put("orderedByComponent", ordered);
        p.billing.put("components", cmp);
        p.billing.put("impact", impact);
    }
}
