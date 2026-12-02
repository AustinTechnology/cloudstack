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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.windows.api.response.SplaHostResponse;
import org.apache.cloudstack.licensing.windows.api.response.SplaVmResponse;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The read side of the windows lane: the Instances and Hosts views (DESIGN 11). Reads the sampler's and evaluator's tables; nothing here writes. */
public class WindowsViews {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final String LATEST_VM_DAY = "SELECT MAX(day) AS d FROM cloud.spla_vm_day";
    static final String LATEST_CLOSED_DAY = "SELECT MAX(day) AS d FROM cloud.spla_day WHERE closed = 1";
    static final String VM_ROWS = "SELECT vm_id, vm_uuid, vm_name, domain_id, os_class, os_source, exempt_reason, vcpu, vcpu_source, hours, gap, state_at_last FROM cloud.spla_vm_day "
            + "WHERE day = ? ORDER BY vm_name";
    static final String VM_UNITS = "SELECT unit_id, product_key, quantity, exceptions_json FROM cloud.spla_unit_day WHERE day = ? AND unit_kind = 'vm'";
    static final String VM_EXEMPTIONS = "SELECT vm_id, product_key, reason FROM cloud.spla_assignment WHERE removed IS NULL AND vm_id IS NOT NULL AND reason <> 'declared' "
            + "AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?)";
    static final String HOSTS = "SELECT h.id AS host_id, h.uuid AS host_uuid, h.name AS host_name, h.hypervisor_type AS hypervisor, h.status AS status, c.name AS cluster_name "
            + "FROM cloud.host h LEFT JOIN cloud.cluster c ON c.id = h.cluster_id WHERE h.type = 'Routing' AND h.removed IS NULL ORDER BY c.name, h.name";
    static final String HOST_WINDOWS_VMS = "SELECT x.host_id AS host_id, COUNT(DISTINCT d.vm_id) AS vms FROM cloud.spla_vm_host_day x "
            + "JOIN cloud.spla_vm_day d ON d.day = x.day AND d.vm_id = x.vm_id WHERE x.day = ? AND d.os_class = 'windows_server' GROUP BY x.host_id";
    static final String HOST_POSITION = "SELECT unit_id, product_key, SUM(quantity) AS quantity FROM cloud.spla_unit_day WHERE day = ? AND unit_kind = 'host' GROUP BY unit_id, product_key";

    @Inject
    private DomainDao domainDao;
    @Inject
    private VmClassStore classes;
    @Inject
    private HostProfileStore profiles;

    private final HostSeed seed = new HostSeed();

    private static LocalDate latestVmDay() {
        Row r = LicensingDb.queryOne(LATEST_VM_DAY);
        return r == null ? null : r.date("d");
    }

    /** The latest closed GMT day, or the latest sampled day while none is closed yet. */
    private static LocalDate latestClosedDay() {
        Row r = LicensingDb.queryOne(LATEST_CLOSED_DAY);
        return r == null || r.date("d") == null ? latestVmDay() : r.date("d");
    }

    private static String plain(java.math.BigDecimal b) {
        return b == null ? null : b.stripTrailingZeros().toPlainString();
    }

    private static Set<String> codes(String exceptionsJson) {
        Set<String> out = new TreeSet<>();
        if (exceptionsJson == null) {
            return out;
        }
        try {
            for (JsonNode n : MAPPER.readTree(exceptionsJson)) {
                out.add(n.path("code").asText());
            }
        } catch (java.io.IOException e) {
            out.add("unreadable");
        }
        return out;
    }

    /**
     * The VMs of the latest sampled day. {@code domainIds} null = every domain. Customers (admin false) never see the override reason or dates.
     */
    public List<SplaVmResponse> vms(Set<Long> domainIds, String vmUuid, String osClass, String keyword, boolean admin) {
        List<SplaVmResponse> out = new ArrayList<>();
        LocalDate day = latestVmDay();
        if (day == null) {
            return out;
        }
        Map<Long, List<String>> products = new HashMap<>();
        Map<Long, Set<String>> exceptions = new HashMap<>();
        for (Row r : LicensingDb.query(VM_UNITS, day)) {
            long vm = r.lng("unit_id", 0);
            if (r.dec("quantity") != null && r.dec("quantity").signum() > 0) {
                products.computeIfAbsent(vm, k -> new ArrayList<>()).add(r.str("product_key") + " " + plain(r.dec("quantity")));
            }
            exceptions.computeIfAbsent(vm, k -> new TreeSet<>()).addAll(codes(r.str("exceptions_json")));
        }
        Map<Long, Set<String>> exemptions = new HashMap<>();
        for (Row r : LicensingDb.query(VM_EXEMPTIONS, day, day)) {
            exemptions.computeIfAbsent(r.lng("vm_id", 0), k -> new TreeSet<>()).add(r.str("product_key") + ": " + r.str("reason"));
        }
        Map<Long, OsOverride> overrides = classes.inForce(day);
        Map<Long, Domain> domains = new HashMap<>();
        String kw = keyword == null ? null : keyword.toLowerCase(Locale.ROOT);
        for (Row r : LicensingDb.query(VM_ROWS, day)) {
            long domain = r.lng("domain_id", 0);
            if (domainIds != null && !domainIds.contains(domain)) {
                continue;
            }
            if (vmUuid != null && !vmUuid.equals(r.str("vm_uuid"))) {
                continue;
            }
            if (osClass != null && !osClass.equals(r.str("os_class"))) {
                continue;
            }
            String name = r.str("vm_name");
            if (kw != null && (name == null || !name.toLowerCase(Locale.ROOT).contains(kw))) {
                continue;
            }
            long vmId = r.lng("vm_id", 0);
            SplaVmResponse v = new SplaVmResponse();
            v.setId(r.str("vm_uuid"));
            v.setName(name);
            Domain d = domains.computeIfAbsent(domain, k -> domainDao.findByIdIncludingRemoved(k));
            v.setDomainName(d == null ? null : d.getName());
            v.setDomainId(d == null ? null : d.getUuid());
            v.setOsClass(r.str("os_class"));
            v.setOsSource(r.str("os_source"));
            v.setExemptReason(r.str("exempt_reason"));
            v.setVcpu(r.integer("vcpu"));
            v.setVcpuSource(r.str("vcpu_source"));
            v.setState(r.str("state_at_last"));
            v.setDay(day.toString());
            v.setHours(r.integer("hours"));
            v.setGap(r.bool("gap"));
            List<String> p = products.get(vmId);
            v.setProducts(p == null ? null : String.join(", ", p));
            Set<String> e = exceptions.get(vmId);
            v.setExceptions(e == null || e.isEmpty() ? null : String.join(", ", e));
            Set<String> x = exemptions.get(vmId);
            v.setExemptions(x == null ? null : String.join("; ", x));
            OsOverride o = overrides.get(vmId);
            if (admin && o != null) {
                v.setOverrideReason(o.reason);
                v.setOverrideFrom(o.validFrom.toString());
                v.setOverrideTo(o.validTo == null ? null : o.validTo.toString());
            }
            out.add(v);
        }
        return out;
    }

    /** Hosts of type Routing with the profile in force today, the shipped seed as a suggestion where there is none, and the Windows position of the latest closed day. */
    public List<SplaHostResponse> hosts(String hostUuid, String keyword, boolean unprofiledOnly) {
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        Map<Long, HostProfile> inForce = profiles.inForce(today);
        LocalDate day = latestClosedDay();
        Map<Long, Long> windowsVms = new HashMap<>();
        Map<Long, Map<String, String>> position = new HashMap<>();
        if (day != null) {
            for (Row r : LicensingDb.query(HOST_WINDOWS_VMS, day)) {
                windowsVms.put(r.lng("host_id", 0), r.lng("vms", 0));
            }
            for (Row r : LicensingDb.query(HOST_POSITION, day)) {
                position.computeIfAbsent(r.lng("unit_id", 0), k -> new TreeMap<>()).put(r.str("product_key"), plain(r.dec("quantity")));
            }
        }
        String kw = keyword == null ? null : keyword.toLowerCase(Locale.ROOT);
        List<SplaHostResponse> out = new ArrayList<>();
        for (Row r : LicensingDb.query(HOSTS)) {
            long id = r.lng("host_id", 0);
            if (hostUuid != null && !hostUuid.equals(r.str("host_uuid"))) {
                continue;
            }
            String name = r.str("host_name");
            if (kw != null && (name == null || !name.toLowerCase(Locale.ROOT).contains(kw))) {
                continue;
            }
            HostProfile p = inForce.get(id);
            if (unprofiledOnly && p != null) {
                continue;
            }
            SplaHostResponse h = new SplaHostResponse();
            h.setId(r.str("host_uuid"));
            h.setName(name);
            h.setCluster(r.str("cluster_name"));
            h.setHypervisor(r.str("hypervisor"));
            h.setState(r.str("status"));
            if (p != null) {
                h.setProfileId(p.uuid);
                h.setSockets(p.sockets);
                h.setCoresPerSocket(p.coresPerSocket);
                h.setCores(p.cores());
                h.setEdition(p.edition);
                h.setNote(p.note);
                h.setValidFrom(p.validFrom.toString());
                h.setValidTo(p.validTo == null ? null : p.validTo.toString());
            } else {
                final SplaHostResponse target = h;
                seed.suggest(r.str("cluster_name"), name).ifPresent(s -> {
                    target.setSuggestedSockets(s.sockets);
                    target.setSuggestedCoresPerSocket(s.coresPerSocket);
                    target.setSuggestedEdition(s.edition);
                    target.setSuggestedSource(s.source);
                });
            }
            if (day != null) {
                h.setPositionDay(day.toString());
                h.setWindowsVms(windowsVms.containsKey(id) ? windowsVms.get(id).intValue() : 0);
                Map<String, String> pos = position.get(id);
                if (pos != null) {
                    StringBuilder b = new StringBuilder();
                    for (Map.Entry<String, String> e : pos.entrySet()) {
                        b.append(b.length() > 0 ? ", " : "").append(e.getKey()).append(' ').append(e.getValue());
                    }
                    h.setPosition(b.toString());
                }
            }
            out.add(h);
        }
        return out;
    }
}
