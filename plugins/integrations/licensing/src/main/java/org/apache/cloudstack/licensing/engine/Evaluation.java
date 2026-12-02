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
package org.apache.cloudstack.licensing.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.apache.cloudstack.licensing.assign.Assignment;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.spi.HostCoreProvider;
import org.apache.cloudstack.licensing.spi.HostCores;
import org.apache.cloudstack.licensing.spi.OsClassification;
import org.apache.cloudstack.licensing.spi.UserCount;
import org.apache.cloudstack.licensing.spi.UserCountProvider;

/**
 * The four evaluators of one GMT day (DESIGN 3.2): {@code vm_vcpu}, {@code host_core}, {@code user_count}, {@code declared_qty}, then {@code implies}.
 * Pure: facts and providers in, unit rows out, so the RECON numbers and the worked cases are tested without a database. Unknown facts become an
 * exception row with quantity 0 (never a block, never a guess); the exception travels with the row into the report and the preview.
 */
public final class Evaluation {
    public static final String UNKNOWN_OS = "unknown_os";
    public static final String DESKTOP_OS = "desktop_os";
    public static final String UNKNOWN_CORES = "unknown_cores";
    public static final String HOST_CORES_UNKNOWN = "host_cores_unknown";
    public static final String NO_COUNT = "no_count";
    public static final String STALE_COUNT = "stale_count";
    public static final String GAP = "gap";
    private static final int SCALE = 4;
    private static final int HOURS_PER_DAY = 24;

    private final LocalDate day;
    private final List<Product> products;
    private final List<VmDayFact> vms;
    private final List<Assignment> assignments;
    private final HostCoreProvider hosts;
    private final UserCountProvider users;

    public Evaluation(LocalDate day, List<Product> products, List<VmDayFact> vms, List<Assignment> assignments, HostCoreProvider hosts, UserCountProvider users) {
        this.day = day;
        this.products = products;
        this.vms = vms;
        this.assignments = assignments;
        this.hosts = hosts;
        this.users = users;
    }

    public List<UnitRow> run() {
        List<UnitRow> out = new ArrayList<>();
        for (Product p : products) {
            switch (p.basis) {
                case Product.VM_VCPU:
                    vmVcpu(p, out);
                    break;
                case Product.HOST_CORE:
                    hostCore(p, out);
                    break;
                case Product.USER_COUNT:
                    userCount(p, out);
                    break;
                default:
                    declaredQty(p, out);
                    break;
            }
        }
        implies(out);
        return out;
    }

    // ---------------------------------------------------------------- exemptions

    /** The flags of the exemptions on the product that name this VM or its domain. */
    private boolean[] exempt(String key, Long vmId, long domainId) {
        boolean report = false;
        boolean bill = false;
        for (Assignment a : assignments) {
            if (a.declaration() || !a.productKey.equals(key)) {
                continue;
            }
            boolean hit = "vm".equals(a.scope) ? vmId != null && vmId.equals(a.vmId) : a.domainId == domainId;
            if (hit) {
                report |= !a.report;
                bill |= !a.bill;
            }
        }
        return new boolean[] {report, bill};
    }

    private UnitRow row(Product p, Long domain, String kind, long id, String label, BigDecimal q, boolean[] ex) {
        UnitRow r = new UnitRow(day, p.key, p.version, domain, kind, id, label);
        r.qty(q, ex[0] ? BigDecimal.ZERO : q, ex[1] ? BigDecimal.ZERO : q);
        return r;
    }

    // ---------------------------------------------------------------- vm_vcpu

    private boolean counts(Product p, VmDayFact v) {
        return v.present() && ("allocated".equals(p.vmStateBasis) || v.ranOnDay());
    }

    /** ceil_to(max(vcpu, min), pack) x hours/24 when weighted. */
    static BigDecimal cores(Product p, int vcpu, int hours) {
        int q = p.minPerVm == null ? vcpu : Math.max(vcpu, p.minPerVm);
        q = ceilTo(q, p.packSize);
        BigDecimal b = BigDecimal.valueOf(q);
        if ("hours".equals(p.dayWeighting)) {
            b = b.multiply(BigDecimal.valueOf(Math.min(hours, HOURS_PER_DAY))).divide(BigDecimal.valueOf(HOURS_PER_DAY), SCALE, RoundingMode.HALF_UP);
        }
        return b.setScale(SCALE, RoundingMode.HALF_UP);
    }

    static int ceilTo(int n, Integer pack) {
        return pack == null || pack <= 1 ? n : ((n + pack - 1) / pack) * pack;
    }

    private void vmVcpu(Product p, List<UnitRow> out) {
        Set<Long> counted = new LinkedHashSet<>();
        String cls = p.osClass();
        if (cls != null) {
            for (VmDayFact v : vms) {
                if (!counts(p, v)) {
                    continue;
                }
                if (cls.equals(v.osClass)) {
                    boolean[] ex = exempt(p.key, v.vmId, v.domainId);
                    if (v.exemptReason != null) {
                        ex = new boolean[] {true, true};
                    }
                    out.add(vmRow(p, v, ex));
                    counted.add(v.vmId);
                } else if (OsClassification.UNKNOWN.equals(v.osClass)) {
                    out.add(new UnitRow(day, p.key, p.version, v.domainId, UnitRow.VM, v.vmId, v.name).exception(UNKNOWN_OS, v.name));
                } else if (OsClassification.WINDOWS_DESKTOP.equals(v.osClass) && OsClassification.WINDOWS_SERVER.equals(cls)) {
                    out.add(new UnitRow(day, p.key, p.version, v.domainId, UnitRow.VM, v.vmId, v.name).exception(DESKTOP_OS, v.name));
                }
            }
        }
        for (Assignment a : assignments) {
            if (!a.declaration() || !a.productKey.equals(p.key)) {
                continue;
            }
            if ("vm".equals(a.scope)) {
                VmDayFact v = find(a.vmId);
                if (v == null || !counts(p, v) || counted.contains(v.vmId)) {
                    continue;
                }
                out.add(vmRow(p, v, exempt(p.key, v.vmId, v.domainId)));
                counted.add(v.vmId);
            } else {
                BigDecimal q = a.quantity.setScale(SCALE, RoundingMode.HALF_UP);
                out.add(row(p, a.domainId, UnitRow.ASSIGNMENT, a.id, "domain declaration", q, exempt(p.key, null, a.domainId)));
            }
        }
    }

    private UnitRow vmRow(Product p, VmDayFact v, boolean[] ex) {
        if (v.vcpu == null) {
            return new UnitRow(day, p.key, p.version, v.domainId, UnitRow.VM, v.vmId, v.name).exception(UNKNOWN_CORES, v.name);
        }
        UnitRow r = row(p, v.domainId, UnitRow.VM, v.vmId, v.name, cores(p, v.vcpu, v.hours), ex);
        if (v.gap) {
            r.exception(GAP, v.name);
        }
        return r;
    }

    private VmDayFact find(Long vmId) {
        for (VmDayFact v : vms) {
            if (vmId != null && v.vmId == vmId) {
                return v;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- host_core

    private void hostCore(Product p, List<UnitRow> out) {
        Map<Long, List<VmDayFact>> byHost = new TreeMap<>();
        for (VmDayFact v : vms) {
            if (!counts(p, v) || !p.osClass().equals(v.osClass) || exempt(p.key, v.vmId, v.domainId)[0]) {
                continue;
            }
            for (Long h : v.hostIds) {
                byHost.computeIfAbsent(h, k -> new ArrayList<>()).add(v);
            }
        }
        for (Map.Entry<Long, List<VmDayFact>> e : byHost.entrySet()) {
            long hostId = e.getKey();
            Optional<HostCores> hc = hosts.cores(hostId, day);
            if (!hc.isPresent()) {
                out.add(new UnitRow(day, p.key, p.version, null, UnitRow.HOST, hostId, "host#" + hostId).exception(HOST_CORES_UNKNOWN, "host#" + hostId));
                continue;
            }
            if (!p.edition.equals(hc.get().edition())) {
                continue;
            }
            int perProcessor = p.minPerProcessor == null ? hc.get().coresPerSocket() : Math.max(hc.get().coresPerSocket(), p.minPerProcessor);
            int cores = perProcessor * hc.get().sockets();
            if (p.minPerHost != null) {
                cores = Math.max(cores, p.minPerHost);
            }
            int vmCount = e.getValue().size();
            int q = "std".equals(p.edition) ? cores * ceilDiv(vmCount, p.osesPerSet == null ? 1 : p.osesPerSet) : cores;
            q = ceilTo(q, p.packSize);
            BigDecimal b = BigDecimal.valueOf(q).setScale(SCALE, RoundingMode.HALF_UP);
            UnitRow r = new UnitRow(day, p.key, p.version, null, UnitRow.HOST, hostId, "host#" + hostId).qty(b, b, b);
            Map<Long, Integer> share = new TreeMap<>();
            for (VmDayFact v : e.getValue()) {
                share.merge(v.domainId, 1, Integer::sum);
            }
            StringBuilder d = new StringBuilder("{\"vms\":" + vmCount + ",\"cores\":" + cores + ",\"domains\":{");
            boolean first = true;
            for (Map.Entry<Long, Integer> s : share.entrySet()) {
                d.append(first ? "" : ",").append('"').append(s.getKey()).append("\":").append(s.getValue());
                first = false;
            }
            r.detailJson = d.append("}}").toString();
            out.add(r);
        }
    }

    private static int ceilDiv(int a, int b) {
        return (a + b - 1) / b;
    }

    // ---------------------------------------------------------------- user_count

    private void userCount(Product p, List<UnitRow> out) {
        Map<Long, Assignment> overrides = new LinkedHashMap<>();
        for (Assignment a : assignments) {
            if (a.declaration() && a.productKey.equals(p.key) && "domain".equals(a.scope)) {
                overrides.put(a.domainId, a);
            }
        }
        Set<Long> domains = new LinkedHashSet<>(overrides.keySet());
        if (p.usesDirectory()) {
            domains.addAll(users.domainsWithSource(p.key));
        }
        for (Long d : domains) {
            boolean[] ex = exempt(p.key, null, d);
            Assignment o = overrides.get(d);
            if (o != null) {
                out.add(row(p, d, UnitRow.ASSIGNMENT, o.id, "override", o.quantity.setScale(SCALE, RoundingMode.HALF_UP), ex));
                continue;
            }
            Optional<UserCount> c = users.count(d, p.key, day);
            if (!c.isPresent()) {
                out.add(new UnitRow(day, p.key, p.version, d, UnitRow.SOURCE, 0, "no count").exception(NO_COUNT, "domain#" + d));
                continue;
            }
            UnitRow r = row(p, d, UnitRow.SOURCE, c.get().sourceId(), "directory", BigDecimal.valueOf(c.get().count()).setScale(SCALE, RoundingMode.HALF_UP), ex);
            if (c.get().stale()) {
                r.exception(STALE_COUNT, "domain#" + d);
            }
            out.add(r);
        }
    }

    // ---------------------------------------------------------------- declared_qty

    private void declaredQty(Product p, List<UnitRow> out) {
        for (Assignment a : assignments) {
            if (!a.declaration() || !a.productKey.equals(p.key)) {
                continue;
            }
            Long vm = "vm".equals(a.scope) ? a.vmId : null;
            out.add(row(p, a.domainId, UnitRow.ASSIGNMENT, a.id, "declared", a.quantity.setScale(SCALE, RoundingMode.HALF_UP), exempt(p.key, vm, a.domainId)));
        }
    }

    // ---------------------------------------------------------------- implies

    /** The implied product's daily quantity is at least the implying product's: a top-up unit makes up the difference per domain. */
    private void implies(List<UnitRow> out) {
        Map<String, Product> byKey = new HashMap<>();
        for (Product p : products) {
            byKey.put(p.key, p);
        }
        for (int pass = 0; pass <= products.size(); pass++) {
            boolean changed = false;
            for (Product implying : products) {
                Product implied = implying.impliesKey == null ? null : byKey.get(implying.impliesKey);
                if (implied == null) {
                    continue;
                }
                for (Long d : domainsOf(out, implying.key)) {
                    BigDecimal[] have = totals(out, implying.key, d);
                    BigDecimal[] target = totals(out, implied.key, d);
                    BigDecimal[] diff = new BigDecimal[3];
                    boolean need = false;
                    for (int i = 0; i < 3; i++) {
                        diff[i] = have[i].subtract(target[i]);
                        need |= diff[i].signum() > 0;
                    }
                    if (!need) {
                        continue;
                    }
                    UnitRow top = null;
                    for (UnitRow r : out) {
                        if (r.productKey.equals(implied.key) && UnitRow.IMPLIED.equals(r.unitKind) && d.equals(r.domainId)) {
                            top = r;
                        }
                    }
                    if (top == null) {
                        top = new UnitRow(day, implied.key, implied.version, d, UnitRow.IMPLIED, 0, "implied by " + implying.key);
                        out.add(top);
                    }
                    top.qty(top.quantity.add(diff[0].max(BigDecimal.ZERO)), top.reportQty.add(diff[1].max(BigDecimal.ZERO)), top.billQty.add(diff[2].max(BigDecimal.ZERO)));
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }
    }

    private static Set<Long> domainsOf(Collection<UnitRow> rows, String key) {
        Set<Long> s = new LinkedHashSet<>();
        for (UnitRow r : rows) {
            if (r.productKey.equals(key) && r.domainId != null) {
                s.add(r.domainId);
            }
        }
        return s;
    }

    /** quantity, report and bill sums of one product in one domain. */
    private static BigDecimal[] totals(Collection<UnitRow> rows, String key, Long domain) {
        BigDecimal[] t = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        for (UnitRow r : rows) {
            if (r.productKey.equals(key) && domain.equals(r.domainId)) {
                t[0] = t[0].add(r.quantity);
                t[1] = t[1].add(r.reportQty);
                t[2] = t[2].add(r.billQty);
            }
        }
        return t;
    }
}
