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
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.assign.AssignmentManager;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.spi.HostCoreProvider;
import org.apache.cloudstack.licensing.spi.HostCores;
import org.apache.cloudstack.licensing.spi.LicensingProviders;
import org.apache.cloudstack.licensing.spi.UserCount;
import org.apache.cloudstack.licensing.spi.UserCountProvider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Evaluates a GMT day (DESIGN 7.1): loads the day's VM facts, the products and assignments in force and the lane providers, runs {@link Evaluation}
 * and replaces the day's {@code spla_unit_day} and {@code spla_domain_day} rows in one transaction. A day inside a frozen period is never touched.
 */
public class DayEvaluator {
    private static final Logger LOG = LogManager.getLogger(DayEvaluator.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    private ProductStore products;
    @Inject
    private AssignmentManager assignments;
    @Inject
    private LicensingProviders providers;

    /** What an evaluation wrote. */
    public static final class Outcome {
        public final LocalDate day;
        public final int vms;
        public final int units;
        public final int exceptions;
        public final boolean gapFilled;

        Outcome(LocalDate day, int vms, int units, int exceptions, boolean gapFilled) {
            this.day = day;
            this.vms = vms;
            this.units = units;
            this.exceptions = exceptions;
            this.gapFilled = gapFilled;
        }
    }

    /**
     * Evaluates the day. {@code closing} marks it final (a closed GMT day whose last sample is in): the gap fill for a day the management server missed
     * entirely runs first. Returns null for a frozen day.
     */
    public Outcome evaluate(LocalDate day, boolean closing) {
        if (providers.frozenPeriodFor(day) != null) {
            return null;
        }
        boolean filled = closing && fillMissingDay(day);
        List<VmDayFact> facts = loadFacts(day);
        List<UnitRow> rows = new Evaluation(day, products.inForce(day), facts, assignments.inForce(day), hostProvider(), userProvider()).run();
        persist(day, closing, facts.size(), rows, filled);
        int exceptions = 0;
        for (UnitRow r : rows) {
            exceptions += r.exceptions.size();
        }
        return new Outcome(day, facts.size(), rows.size(), exceptions, filled);
    }

    private HostCoreProvider hostProvider() {
        return new HostCoreProvider() {
            @Override
            public Optional<HostCores> cores(long hostId, LocalDate d) {
                return providers.hostCores(hostId, d);
            }
        };
    }

    private UserCountProvider userProvider() {
        return new UserCountProvider() {
            @Override
            public Optional<UserCount> count(long domainId, String productKey, LocalDate d) {
                return providers.userCount(domainId, productKey, d);
            }

            @Override
            public Set<Long> domainsWithSource(String productKey) {
                return providers.domainsWithSource(productKey);
            }
        };
    }

    List<VmDayFact> loadFacts(LocalDate day) {
        Map<Long, VmDayFact> byId = new LinkedHashMap<>();
        for (Row r : LicensingDb.query("SELECT vm_id, vm_uuid, vm_name, domain_id, os_class, exempt_reason, vcpu, vcpu_source, samples, running_samples, hours, gap "
                + "FROM cloud.spla_vm_day WHERE day = ?", day)) {
            VmDayFact f = new VmDayFact();
            f.vmId = r.lng("vm_id", 0);
            f.vmUuid = r.str("vm_uuid");
            f.name = r.str("vm_name");
            f.domainId = r.lng("domain_id", 0);
            f.osClass = r.str("os_class");
            f.exemptReason = r.str("exempt_reason");
            f.vcpu = r.integer("vcpu");
            f.vcpuSource = r.str("vcpu_source");
            f.samples = r.integer("samples", 0);
            f.runningSamples = r.integer("running_samples", 0);
            f.hours = r.integer("hours", 0);
            f.gap = r.bool("gap");
            byId.put(f.vmId, f);
        }
        for (Row r : LicensingDb.query("SELECT vm_id, host_id FROM cloud.spla_vm_host_day WHERE day = ?", day)) {
            VmDayFact f = byId.get(r.lng("vm_id", 0));
            if (f != null) {
                f.hostIds.add(r.lng("host_id", 0));
            }
        }
        return new ArrayList<>(byId.values());
    }

    /**
     * A day with no sample at all (the management server was down the whole day) is completed from the previous day for the VMs that were alive at its
     * last hour, marked {@code gap=1}. A partly missed day needs no fill: hours count from the first to the last sample. Returns true when rows were added.
     */
    boolean fillMissingDay(LocalDate day) {
        Row have = LicensingDb.queryOne("SELECT COUNT(*) AS n FROM cloud.spla_vm_day WHERE day = ?", day);
        if (have != null && have.lng("n", 0) > 0) {
            return false;
        }
        LocalDate prev = day.minusDays(1);
        return LicensingDb.transaction((Connection c) -> {
            int n = LicensingDb.update(c, "INSERT INTO cloud.spla_vm_day (day, vm_id, vm_uuid, vm_name, domain_id, account_id, guest_os_id, os_class, os_source, exempt_reason, "
                    + "vcpu, vcpu_source, samples, running_samples, hours, gap, first_sample, last_sample, state_at_last) "
                    + "SELECT ?, vm_id, vm_uuid, vm_name, domain_id, account_id, guest_os_id, os_class, os_source, exempt_reason, vcpu, vcpu_source, 0, "
                    + "IF(state_at_last IN ('Running', 'Migrating'), 1, 0), 24, 1, TIMESTAMP(?, '00:00:00'), TIMESTAMP(?, '23:00:00'), state_at_last "
                    + "FROM cloud.spla_vm_day WHERE day = ? AND HOUR(last_sample) >= 23", day, day, day, prev);
            if (n > 0) {
                LicensingDb.update(c, "INSERT INTO cloud.spla_vm_host_day (day, vm_id, host_id, samples, last_sample) "
                        + "SELECT ?, h.vm_id, h.host_id, 0, TIMESTAMP(?, '23:00:00') FROM cloud.spla_vm_host_day h "
                        + "JOIN cloud.spla_vm_day d ON d.day = ? AND d.vm_id = h.vm_id WHERE h.day = ?", day, day, day, prev);
            }
            return n > 0;
        });
    }

    private void persist(LocalDate day, boolean closing, int vmCount, List<UnitRow> rows, boolean filled) {
        Instant now = Instant.now();
        LicensingDb.transaction((Connection c) -> {
            LicensingDb.update(c, "DELETE FROM cloud.spla_unit_day WHERE day = ?", day);
            LicensingDb.update(c, "DELETE FROM cloud.spla_domain_day WHERE day = ?", day);
            Map<String, Agg> byDomainProduct = new TreeMap<>();
            for (UnitRow r : rows) {
                LicensingDb.insert(c, "INSERT INTO cloud.spla_unit_day (day, product_key, product_version, domain_id, unit_kind, unit_id, unit_label, quantity, report_qty, bill_qty, "
                        + "exceptions_json, detail_json, evaluated) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        day, r.productKey, r.productVersion, r.domainId, r.unitKind, r.unitId, r.unitLabel, r.quantity, r.reportQty, r.billQty, exceptionsJson(r), r.detailJson, now);
                if (r.domainId != null) {
                    byDomainProduct.computeIfAbsent(r.domainId + "|" + r.productKey, k -> new Agg(r)).add(r);
                }
            }
            for (Agg a : byDomainProduct.values()) {
                LicensingDb.insert(c, "INSERT INTO cloud.spla_domain_day (day, domain_id, product_key, product_version, quantity, unit_count, report_qty, bill_qty, exceptions_json, evaluated) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?)", day, a.domainId, a.productKey, a.productVersion, a.quantity, a.units, a.reportQty, a.billQty, a.exceptionsJson(), now);
            }
            LicensingDb.update(c, "INSERT INTO cloud.spla_day (day, closed, gap_filled, vm_count, unit_count, evaluated) VALUES (?,?,?,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE closed = GREATEST(closed, VALUES(closed)), gap_filled = GREATEST(gap_filled, VALUES(gap_filled)), vm_count = VALUES(vm_count), "
                    + "unit_count = VALUES(unit_count), evaluated = VALUES(evaluated)", day, closing, filled, vmCount, rows.size(), now);
            return null;
        });
        LOG.debug("Licensing evaluated {} ({}): {} VMs, {} unit rows", day, closing ? "closed" : "open", vmCount, rows.size());
    }

    private static String exceptionsJson(UnitRow r) {
        if (r.exceptions.isEmpty()) {
            return null;
        }
        List<Map<String, String>> l = new ArrayList<>();
        for (String[] e : r.exceptions) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("code", e[0]);
            m.put("detail", e[1]);
            l.add(m);
        }
        try {
            return MAPPER.writeValueAsString(l);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** Sums of one domain and product for the day. */
    private static final class Agg {
        final long domainId;
        final String productKey;
        final int productVersion;
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal reportQty = BigDecimal.ZERO;
        BigDecimal billQty = BigDecimal.ZERO;
        int units;
        final Map<String, Integer> codes = new TreeMap<>();

        Agg(UnitRow first) {
            this.domainId = first.domainId;
            this.productKey = first.productKey;
            this.productVersion = first.productVersion;
        }

        void add(UnitRow r) {
            quantity = quantity.add(r.quantity);
            reportQty = reportQty.add(r.reportQty);
            billQty = billQty.add(r.billQty);
            if (r.quantity.signum() > 0) {
                units++;
            }
            for (String[] e : r.exceptions) {
                codes.merge(e[0], 1, Integer::sum);
            }
        }

        String exceptionsJson() {
            if (codes.isEmpty()) {
                return null;
            }
            try {
                return MAPPER.writeValueAsString(codes);
            } catch (java.io.IOException e) {
                return null;
            }
        }
    }

    /** Domain ids and product keys that a period read needs; kept here so the SQL lives next to the writes it reads back. */
    public List<UnitRow> loadUnitRows(String productKey, LocalDate from, LocalDate toInclusive, Set<Long> domainIds) {
        StringBuilder sql = new StringBuilder("SELECT day, product_key, product_version, domain_id, unit_kind, unit_id, unit_label, quantity, report_qty, bill_qty, exceptions_json "
                + "FROM cloud.spla_unit_day WHERE product_key = ? AND day >= ? AND day <= ?");
        List<Object> p = new ArrayList<>();
        p.add(productKey);
        p.add(from);
        p.add(toInclusive);
        if (domainIds != null) {
            if (domainIds.isEmpty()) {
                return new ArrayList<>();
            }
            sql.append(" AND domain_id IN (");
            boolean first = true;
            for (Long d : domainIds) {
                sql.append(first ? "?" : ",?");
                first = false;
                p.add(d);
            }
            sql.append(")");
        }
        List<UnitRow> out = new ArrayList<>();
        for (Row r : LicensingDb.query(sql.toString(), p.toArray())) {
            UnitRow u = new UnitRow(r.date("day"), r.str("product_key"), r.integer("product_version", 1), r.lng("domain_id"), r.str("unit_kind"), r.lng("unit_id", 0), r.str("unit_label"));
            u.qty(r.dec("quantity"), r.dec("report_qty"), r.dec("bill_qty"));
            String ej = r.str("exceptions_json");
            if (ej != null) {
                try {
                    for (com.fasterxml.jackson.databind.JsonNode n : MAPPER.readTree(ej)) {
                        u.exception(n.path("code").asText(), n.path("detail").asText());
                    }
                } catch (java.io.IOException e) {
                    LOG.debug("Unreadable exceptions_json on a unit row: {}", e.getMessage());
                }
            }
            out.add(u);
        }
        return out;
    }
}
