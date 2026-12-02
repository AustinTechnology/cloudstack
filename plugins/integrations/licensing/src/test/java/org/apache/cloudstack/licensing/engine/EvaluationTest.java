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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.cloudstack.licensing.assign.Assignment;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.spi.HostCoreProvider;
import org.apache.cloudstack.licensing.spi.HostCores;
import org.apache.cloudstack.licensing.spi.UserCount;
import org.apache.cloudstack.licensing.spi.UserCountProvider;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The evaluators against the seed catalogue: the 8-core minimum, packs, hours, host cores, declarations, exemptions, directory counts, implied products. */
public class EvaluationTest {
    private static final LocalDate DAY = LocalDate.parse("2027-01-10");
    private static final long CUSTOMER = 5L;
    private static final long ROOT = 1L;
    private static Map<String, Product> seed;

    private static synchronized Map<String, Product> seed() throws Exception {
        if (seed == null) {
            seed = new HashMap<>();
            try (java.io.InputStream in = EvaluationTest.class.getResourceAsStream("/org/apache/cloudstack/licensing/licensing-catalogue-seed.json")) {
                for (JsonNode n : new ObjectMapper().readTree(in).path("products")) {
                    Product p = new Product();
                    Map<String, String> m = new HashMap<>();
                    n.fields().forEachRemaining(e -> m.put(e.getKey(), e.getValue().asText()));
                    p.key = m.remove("key");
                    p.apply(m);
                    p.validFrom = LocalDate.parse("2026-12-01");
                    p.validate();
                    seed.put(p.key, p);
                }
            }
        }
        return seed;
    }

    private static List<Product> products(String... keys) throws Exception {
        List<Product> out = new ArrayList<>();
        for (String k : keys) {
            out.add(seed().get(k));
        }
        return out;
    }

    private static VmDayFact vm(long id, long domain, String cls, Integer vcpu, int hours, int running) {
        return new VmDayFact(id, "vm" + id, domain, cls, vcpu, hours, running);
    }

    private static Assignment asg(String product, String scope, Long vm, long domain, String reason, String qty) {
        Assignment a = new Assignment();
        a.id = vm != null ? vm : domain * 100;
        a.productKey = product;
        a.scope = scope;
        a.vmId = vm;
        a.domainId = domain;
        a.reason = reason;
        a.quantity = qty == null ? null : new BigDecimal(qty);
        a.report = !(reason.startsWith("byol") || reason.equals("internal") || reason.equals("eval"));
        a.bill = a.report && !reason.equals("bundled");
        a.validFrom = LocalDate.parse("2027-01-01");
        return a;
    }

    private static final HostCoreProvider NO_HOSTS = (h, d) -> Optional.empty();
    private static final UserCountProvider NO_USERS = (d, k, day) -> Optional.empty();

    private static List<UnitRow> run(List<Product> p, List<VmDayFact> vms, List<Assignment> a, HostCoreProvider h, UserCountProvider u) {
        return new Evaluation(DAY, p, vms, a, h, u).run();
    }

    private static UnitRow find(List<UnitRow> rows, String product, String kind, long id) {
        for (UnitRow r : rows) {
            if (r.productKey.equals(product) && r.unitKind.equals(kind) && r.unitId == id) {
                return r;
            }
        }
        return null;
    }

    private static void assertQty(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    @Test
    public void windowsChargebackAppliesTheEightCoreMinimumAndHours() throws Exception {
        List<UnitRow> rows = run(products("win.vm.vcpu", "win.vm.core2"), Arrays.asList(vm(1, CUSTOMER, "windows_server", 2, 24, 24), vm(2, CUSTOMER, "windows_server", 12, 12, 12)),
                Collections.emptyList(), NO_HOSTS, NO_USERS);
        assertQty("8", find(rows, "win.vm.vcpu", "vm", 1).quantity);
        assertQty("6", find(rows, "win.vm.vcpu", "vm", 2).quantity);
        assertQty("8", find(rows, "win.vm.core2", "vm", 1).quantity);
        assertQty("12", find(rows, "win.vm.core2", "vm", 2).quantity);
    }

    @Test
    public void stoppedVmCountsWhenAllocatedNotWhenRunning() throws Exception {
        List<UnitRow> rows = run(products("win.vm.vcpu", "win.vm.core2"), Arrays.asList(vm(1, CUSTOMER, "windows_server", 4, 24, 0)), Collections.emptyList(), NO_HOSTS, NO_USERS);
        assertQty("8", find(rows, "win.vm.vcpu", "vm", 1).quantity);
        assertTrue(find(rows, "win.vm.core2", "vm", 1) == null);
    }

    @Test
    public void unknownFactsAreExceptionsNotZeros() throws Exception {
        List<UnitRow> rows = run(products("win.vm.core2"), Arrays.asList(vm(1, CUSTOMER, "unknown", 4, 24, 24), vm(2, CUSTOMER, "windows_desktop", 4, 24, 24),
                vm(3, CUSTOMER, "windows_server", null, 24, 24), vm(4, CUSTOMER, "linux", 4, 24, 24)), Collections.emptyList(), NO_HOSTS, NO_USERS);
        assertTrue(find(rows, "win.vm.core2", "vm", 1).hasException(Evaluation.UNKNOWN_OS));
        assertTrue(find(rows, "win.vm.core2", "vm", 2).hasException(Evaluation.DESKTOP_OS));
        assertTrue(find(rows, "win.vm.core2", "vm", 3).hasException(Evaluation.UNKNOWN_CORES));
        assertTrue(find(rows, "win.vm.core2", "vm", 4) == null);
    }

    @Test
    public void rootWindowsIsExemptAndStaysOutOfBothQuantities() throws Exception {
        List<UnitRow> rows = run(products("win.vm.vcpu", "win.vm.core2"), Arrays.asList(vm(1, ROOT, "windows_server", 4, 24, 24)),
                Arrays.asList(asg("win.vm.vcpu", "domain", null, ROOT, "internal", null), asg("win.vm.core2", "domain", null, ROOT, "internal", null)), NO_HOSTS, NO_USERS);
        UnitRow r = find(rows, "win.vm.core2", "vm", 1);
        assertQty("8", r.quantity);
        assertQty("0", r.reportQty);
        assertQty("0", r.billQty);
    }

    @Test
    public void bundledExemptionRemovesTheBillOnly() throws Exception {
        List<UnitRow> rows = run(products("win.vm.vcpu"), Arrays.asList(vm(1, CUSTOMER, "windows_server", 4, 24, 24)),
                Arrays.asList(asg("win.vm.vcpu", "vm", 1L, CUSTOMER, "bundled", null)), NO_HOSTS, NO_USERS);
        UnitRow r = find(rows, "win.vm.vcpu", "vm", 1);
        assertQty("8", r.reportQty);
        assertQty("0", r.billQty);
    }

    @Test
    public void sqlOnATwoVcpuVmCountsFourCoresAsTwoPacks() throws Exception {
        List<UnitRow> rows = run(products("sql.std.core"), Arrays.asList(vm(1, CUSTOMER, "linux", 2, 24, 24)),
                Arrays.asList(asg("sql.std.core", "vm", 1L, CUSTOMER, "declared", null)), NO_HOSTS, NO_USERS);
        UnitRow r = find(rows, "sql.std.core", "vm", 1);
        assertQty("4", r.quantity);
        assertEquals(2, r.quantity.intValue() / seed().get("sql.std.core").meterDivisor);
    }

    @Test
    public void declaredSqlOnAVmWithUnknownCoresIsAnException() throws Exception {
        List<UnitRow> rows = run(products("sql.std.core"), Arrays.asList(vm(1, CUSTOMER, "linux", null, 24, 24)),
                Arrays.asList(asg("sql.std.core", "vm", 1L, CUSTOMER, "declared", null)), NO_HOSTS, NO_USERS);
        assertTrue(find(rows, "sql.std.core", "vm", 1).hasException(Evaluation.UNKNOWN_CORES));
    }

    @Test
    public void domainDeclarationsAndSals() throws Exception {
        List<UnitRow> rows = run(products("sql.std.core", "sql.std.sal"), Collections.emptyList(),
                Arrays.asList(asg("sql.std.core", "domain", null, CUSTOMER, "declared", "8"), asg("sql.std.sal", "domain", null, CUSTOMER, "declared", "3")), NO_HOSTS, NO_USERS);
        assertQty("8", find(rows, "sql.std.core", "assignment", CUSTOMER * 100).quantity);
        assertQty("3", find(rows, "sql.std.sal", "assignment", CUSTOMER * 100).quantity);
    }

    @Test
    public void hostCoreStandardAndDatacenter() throws Exception {
        VmDayFact a = vm(1, CUSTOMER, "windows_server", 4, 24, 24);
        VmDayFact b = vm(2, CUSTOMER, "windows_server", 4, 24, 24);
        VmDayFact c = vm(3, CUSTOMER, "windows_server", 4, 24, 24);
        a.hostIds.add(10L);
        b.hostIds.add(10L);
        c.hostIds.add(10L);
        c.hostIds.add(11L);
        HostCoreProvider hosts = (h, d) -> h == 10L ? Optional.of(new HostCores(2, 8, "std")) : (h == 11L ? Optional.of(new HostCores(2, 20, "dc")) : Optional.empty());
        List<UnitRow> rows = run(products("win.std.core", "win.dc.core"), Arrays.asList(a, b, c), Collections.emptyList(), hosts, NO_USERS);
        // host 10, Standard: 16 cores x ceil(3 VMs / 2 OSEs) = 32
        assertQty("32", find(rows, "win.std.core", "host", 10).quantity);
        // host 11, Datacenter: 40 cores
        assertQty("40", find(rows, "win.dc.core", "host", 11).quantity);
        assertTrue(find(rows, "win.dc.core", "host", 10) == null);
    }

    @Test
    public void unknownHostCoresIsAnExceptionAndAustinLevel() throws Exception {
        VmDayFact a = vm(1, CUSTOMER, "windows_server", 4, 24, 24);
        a.hostIds.add(99L);
        List<UnitRow> rows = run(products("win.dc.core"), Arrays.asList(a), Collections.emptyList(), NO_HOSTS, NO_USERS);
        UnitRow r = find(rows, "win.dc.core", "host", 99);
        assertTrue(r.hasException(Evaluation.HOST_CORES_UNKNOWN));
        assertTrue(r.domainId == null);
    }

    @Test
    public void directoryCountOverrideAndNoCount() throws Exception {
        UserCountProvider users = new UserCountProvider() {
            @Override
            public Optional<UserCount> count(long domainId, String productKey, LocalDate day) {
                return domainId == 7 ? Optional.of(new UserCount(70, 25, false)) : (domainId == 8 ? Optional.of(new UserCount(80, 9, true)) : Optional.empty());
            }

            @Override
            public Set<Long> domainsWithSource(String productKey) {
                return new java.util.TreeSet<>(Arrays.asList(7L, 8L, 9L));
            }
        };
        List<UnitRow> rows = run(products("rds.sal"), Collections.emptyList(), Arrays.asList(asg("rds.sal", "domain", null, 8, "declared", "12")), NO_HOSTS, users);
        assertQty("25", find(rows, "rds.sal", "source", 70).quantity);
        assertQty("12", find(rows, "rds.sal", "assignment", 800).quantity);
        UnitRow none = find(rows, "rds.sal", "source", 0);
        assertTrue(none.hasException(Evaluation.NO_COUNT));
        assertQty("0", none.quantity);
        assertTrue(find(rows, "rds.sal", "source", 80) == null);
    }

    @Test
    public void officeImpliesAtLeastAsManyRdsSals() throws Exception {
        UserCountProvider users = new UserCountProvider() {
            @Override
            public Optional<UserCount> count(long domainId, String productKey, LocalDate day) {
                return Optional.of(new UserCount(7, "rds.sal".equals(productKey) ? 10 : 14, false));
            }

            @Override
            public Set<Long> domainsWithSource(String productKey) {
                return Collections.singleton(7L);
            }
        };
        List<UnitRow> rows = run(products("rds.sal", "office.std.sal"), Collections.emptyList(), Collections.emptyList(), NO_HOSTS, users);
        BigDecimal rds = BigDecimal.ZERO;
        for (UnitRow r : rows) {
            if (r.productKey.equals("rds.sal")) {
                rds = rds.add(r.reportQty);
            }
        }
        assertQty("14", rds);
        assertTrue(find(rows, "rds.sal", "implied", 0) != null);
    }
}
