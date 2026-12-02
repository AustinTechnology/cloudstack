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
package org.apache.cloudstack.licensing.report;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.report.ReportBuilder.Adjustment;
import org.apache.cloudstack.licensing.report.ReportBuilder.DomainRef;
import org.apache.cloudstack.licensing.report.ReportBuilder.Exemption;
import org.apache.cloudstack.licensing.report.ReportBuilder.Line;
import org.apache.cloudstack.licensing.report.ReportBuilder.ProductQty;
import org.apache.cloudstack.licensing.report.ReportBuilder.Qty;
import org.apache.cloudstack.licensing.report.ReportBuilder.Result;
import org.junit.Before;
import org.junit.Test;

public class ReportBuilderTest {
    private final Map<Long, DomainRef> domains = new HashMap<>();
    private final Map<String, Product> catalogue = new HashMap<>();

    private Product product(String key, String basis, boolean reportable, String reportBasis) {
        Product p = new Product();
        p.key = key;
        p.version = 1;
        p.name = key + " name";
        p.splaPartNumber = "PN-" + key;
        p.unit = "core";
        p.basis = basis;
        p.reportable = reportable;
        p.reportBasis = reportBasis;
        catalogue.put(key, p);
        return p;
    }

    private static Qty q(String n, int units, String... codes) {
        return new Qty(new BigDecimal(n), units, new TreeSet<>(Arrays.asList(codes)), 0);
    }

    private static Map<Long, Qty> by(Object... kv) {
        Map<Long, Qty> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((Long) kv[i], (Qty) kv[i + 1]);
        }
        return m;
    }

    private DomainRef domain(long id, String name, Long client, String clientName, String cls) {
        DomainRef d = new DomainRef(id, name);
        d.clientId = client;
        d.clientName = clientName;
        d.serviceClass = cls;
        d.root = id == 1;
        domains.put(id, d);
        return d;
    }

    private ReportBuilder.Directory dir() {
        return id -> domains.getOrDefault(id, new DomainRef(id, "domain#" + id));
    }

    private static Line one(Result r, String section, String key) {
        List<Line> hits = new ArrayList<>();
        for (Line l : r.lines) {
            if (l.section.equals(section) && l.productKey.equals(key)) {
                hits.add(l);
            }
        }
        assertEquals(section + " " + key, 1, hits.size());
        return hits.get(0);
    }

    @Before
    public void domains() {
        domain(1, "ROOT", null, null, null);
        domain(10, "acme", 501L, "Acme Pty Ltd", "customer");
        domain(11, "acme-sub", 501L, "Acme Pty Ltd", "customer");
        domain(12, "loose", null, null, null);
        domain(13, "managed", 700L, "Managed Co", "managed-service");
    }

    @Test
    public void customerLinesTotalAndSections() {
        Product core2 = product("win.vm.core2", Product.VM_VCPU, true, "any_day");
        Map<Long, Qty> m = by(PeriodQuantities.AUSTIN, q("40", 5), 1L, q("0", 2), 10L, q("16", 2), 11L, q("8", 1), 12L, q("6", 1), 13L, q("10", 1));
        Result r = ReportBuilder.build(Collections.singletonList(new ProductQty(core2, m)), catalogue, dir(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());

        Line total = one(r, ReportBuilder.TOTAL, "win.vm.core2");
        assertEquals(0, total.quantity.compareTo(new BigDecimal("40")));
        assertEquals("PN-win.vm.core2", total.partNumber);
        assertNull(total.haloClientId);

        // two domains of one Halo client are one customer line (16 + 8)
        Line acme = r.lines.stream().filter(l -> l.section.equals(ReportBuilder.CUSTOMER) && Long.valueOf(501).equals(l.haloClientId)).findFirst().get();
        assertEquals(0, acme.quantity.compareTo(new BigDecimal("24")));
        assertEquals(Long.valueOf(501), acme.haloClientId);
        assertEquals("Acme Pty Ltd", acme.clientName);
        assertEquals("10,11", acme.domainIds);
        assertEquals(3, acme.vmCount);
        // an unmapped domain is its own customer line, shown by domain name, with its reason
        long customers = r.lines.stream().filter(l -> l.section.equals(ReportBuilder.CUSTOMER)).count();
        assertEquals(2, customers);
        Line loose = r.lines.stream().filter(l -> "loose".equals(l.clientName)).findFirst().get();
        assertTrue(loose.basisNote.contains("no Halo client mapped"));
        // ROOT (Q8: exempt, counts 0) and the managed-service customer sit in the internal section, ROOT with a zero quantity
        List<Line> internal = new ArrayList<>();
        for (Line l : r.lines) {
            if (l.section.equals(ReportBuilder.INTERNAL)) {
                internal.add(l);
            }
        }
        assertEquals(2, internal.size());
        assertEquals(0, internal.stream().filter(l -> "ROOT".equals(l.clientName)).findFirst().get().quantity.signum());
        assertEquals(Integer.valueOf(1), r.versions.get("win.vm.core2"));
        // the customer, internal and total quantities add up here: no domain-move note
        assertTrue(!total.basisNote.contains("add up"));
    }

    @Test
    public void totalWithAUnitThatMovedDomainSaysSo() {
        Product core2 = product("win.vm.core2", Product.VM_VCPU, true, "any_day");
        // one VM in two customers' lines (8 + 8) is one VM in the Austin total (8)
        Map<Long, Qty> m = by(PeriodQuantities.AUSTIN, q("8", 1), 10L, q("8", 1), 12L, q("8", 1));
        Result r = ReportBuilder.build(Collections.singletonList(new ProductQty(core2, m)), catalogue, dir(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        Line total = one(r, ReportBuilder.TOTAL, "win.vm.core2");
        assertEquals(0, total.quantity.compareTo(new BigDecimal("8")));
        assertTrue(total.basisNote, total.basisNote.contains("add up to 16"));
    }

    @Test
    public void hostCoreRowsAreInformationUnlessReportable() {
        Product dc = product("win.dc.core", Product.HOST_CORE, false, "any_day");
        Product chargeback = product("win.vm.vcpu", Product.VM_VCPU, false, "any_day");
        Result r = ReportBuilder.build(Arrays.asList(new ProductQty(dc, by(PeriodQuantities.AUSTIN, q("32", 2, "host_cores_unknown"))),
                new ProductQty(chargeback, by(PeriodQuantities.AUSTIN, q("90", 9), 10L, q("90", 9)))), catalogue, dir(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        Line host = one(r, ReportBuilder.HOST, "win.dc.core");
        assertEquals(0, host.quantity.compareTo(new BigDecimal("32")));
        assertTrue(host.basisNote.contains("information only"));
        // information: no total row, no customer rows; the non-reportable chargeback product is not in the report at all
        assertTrue(r.lines.stream().noneMatch(l -> l.section.equals(ReportBuilder.TOTAL)));
        assertTrue(r.lines.stream().noneMatch(l -> l.productKey.equals("win.vm.vcpu")));
        assertEquals(1, r.exceptions.size());
        assertEquals("host_cores_unknown", r.exceptions.get(0).code);

        // the same product made reportable counts in the total
        dc.reportable = true;
        Result r2 = ReportBuilder.build(Collections.singletonList(new ProductQty(dc, by(PeriodQuantities.AUSTIN, q("32", 2)))), catalogue, dir(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        assertEquals(0, one(r2, ReportBuilder.TOTAL, "win.dc.core").quantity.compareTo(new BigDecimal("32")));
    }

    @Test
    public void adjustmentsGoIntoTheTotalAndAreListedWithTheirOriginalPeriod() {
        Product sql = product("sql.std.core", Product.DECLARED_QTY, true, "any_day");
        Product rds = product("rds.sal", Product.USER_COUNT, true, "peak");
        Adjustment minus = new Adjustment();
        minus.productKey = "sql.std.core";
        minus.domainId = 10L;
        minus.quantity = new BigDecimal("-4");
        minus.adjustsPeriod = "halo:2026-11";
        minus.reason = "late BYOL proof";
        Adjustment onlyAdj = new Adjustment();
        onlyAdj.productKey = "rds.sal";
        onlyAdj.quantity = new BigDecimal("3");
        onlyAdj.adjustsPeriod = "halo:2026-11";
        onlyAdj.reason = "missed user";
        Result r = ReportBuilder.build(Collections.singletonList(new ProductQty(sql, by(PeriodQuantities.AUSTIN, q("12", 3), 10L, q("12", 3)))), catalogue, dir(),
                Arrays.asList(minus, onlyAdj), new ArrayList<>(), new ArrayList<>());
        Line total = one(r, ReportBuilder.TOTAL, "sql.std.core");
        assertEquals(0, total.quantity.compareTo(new BigDecimal("8")));
        assertTrue(total.basisNote.contains("includes adjustments -4"));
        // a product with no usage that month still gets its total, from the adjustment alone
        assertEquals(0, one(r, ReportBuilder.TOTAL, "rds.sal").quantity.compareTo(new BigDecimal("3")));
        List<Line> adj = new ArrayList<>();
        for (Line l : r.lines) {
            if (l.section.equals(ReportBuilder.ADJUSTMENT)) {
                adj.add(l);
            }
        }
        assertEquals(2, adj.size());
        assertEquals("halo:2026-11", adj.get(0).adjustsPeriod);
        assertEquals("Acme Pty Ltd", adj.get(0).clientName);
        assertEquals(0, adj.get(0).quantity.compareTo(new BigDecimal("-4")));
        assertEquals(Integer.valueOf(1), r.versions.get("rds.sal"));
    }

    @Test
    public void exemptionsAreListedWithEvidenceAndNotCounted() {
        Product core2 = product("win.vm.core2", Product.VM_VCPU, true, "any_day");
        Exemption x = new Exemption();
        x.productKey = "win.vm.core2";
        x.scope = "vm";
        x.subject = "VM gc-sql01 (acme)";
        x.reason = "byol_lm";
        x.report = false;
        x.bill = false;
        x.agreementRef = "EA-1234";
        x.saEndDate = LocalDate.parse("2027-06-30");
        x.note = "License Mobility via SA";
        x.validFrom = LocalDate.parse("2026-11-15");
        Result r = ReportBuilder.build(Collections.singletonList(new ProductQty(core2, by(PeriodQuantities.AUSTIN, q("8", 1), 10L, q("8", 1)))), catalogue, dir(), new ArrayList<>(),
                Collections.singletonList(x), new ArrayList<>());
        Line l = one(r, ReportBuilder.EXEMPT, "win.vm.core2");
        assertEquals("VM gc-sql01 (acme)", l.clientName);
        assertTrue(l.basisNote.contains("byol_lm") && l.basisNote.contains("not reported"));
        assertTrue(l.detail.contains("EA-1234") && l.detail.contains("SA ends 2027-06-30") && l.detail.contains("License Mobility"));
        assertEquals(0, l.quantity.signum());
    }

    @Test
    public void noCountDaysAndUnitCodesBecomeExceptions() {
        Product rds = product("rds.sal", Product.USER_COUNT, true, "peak");
        Map<Long, Qty> m = by(PeriodQuantities.AUSTIN, new Qty(new BigDecimal("20"), 1, new TreeSet<>(), 0), 10L, new Qty(new BigDecimal("20"), 1, new TreeSet<>(Collections.singleton("stale_count")), 3));
        Result r = ReportBuilder.build(Collections.singletonList(new ProductQty(rds, m)), catalogue, dir(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        Set<String> codes = new TreeSet<>();
        r.exceptions.forEach(n -> codes.add(n.code));
        assertEquals(new TreeSet<>(Arrays.asList("stale_count", "no_count_days")), codes);
        assertEquals("acme", r.exceptions.get(0).subject);
    }
}
