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
package org.apache.cloudstack.halopsa.billing.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Test;

/** Aggregation boundaries: dated mapping inside the month, partial resources, the GMT usage day against AWST, and exclusions. */
public class AggregatorTest {
    private static final Period DEC = Period.of("2026-12");

    private static List<DetailRow> runMonth(Aggregator a, Period p, java.util.function.Function<String, List<UsageRow>> rowsForDay) {
        List<DetailRow> all = new ArrayList<>();
        for (LocalDate d = p.firstDay(); !d.isAfter(p.lastDay()); d = d.plusDays(1)) {
            all.addAll(a.addDay(d, rowsForDay.apply(d.toString())));
        }
        return all;
    }

    @Test
    public void mappingChangeAveragesAndLastDayQuantities() {
        MappingRow before = Fx.domain(10, 100, "2026-11-29", "2026-12-16");
        MappingRow after = Fx.domain(10, 200, "2026-12-16", null);
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        Aggregator a = new Aggregator(DEC, Arrays.asList(vcpu), Fx.attribution(before, after));
        runMonth(a, DEC, d -> Arrays.asList(Fx.vm(d, "vm1", 10, 4, 8192, 24)));
        List<ClientSkuQty> q = a.clientQuantities();
        ClientSkuQty c100 = Fx.find(q, 100, 1);
        ClientSkuQty c200 = Fx.find(q, 200, 1);
        // client 100 had the VM on days 1..15 only: nothing on the last day, 4 x 15 / 31 on average
        assertEquals(0, c100.getLastDayQty().compareTo(BigDecimal.ZERO));
        assertEquals(0, c100.getProposedQty().compareTo(BigDecimal.ZERO));
        assertEquals("1.9355", c100.getAverageQty().setScale(4, java.math.RoundingMode.HALF_UP).toPlainString());
        // client 200 has it from the 16th: 4 on the last day, 4 x 16 / 31 on average
        assertEquals(0, c200.getProposedQty().compareTo(new BigDecimal("4")));
        assertEquals("2.0645", c200.getAverageQty().setScale(4, java.math.RoundingMode.HALF_UP).toPlainString());
    }

    @Test
    public void aMidDayChangeTakesEffectOnTheNextUsageDay() {
        // the first row ends at noon on the 16th: usage day 16 is still evaluated at 00:00 GMT, so it stays with client 100 (DESIGN rule 5)
        MappingRow before = Fx.domain(10, 100, "2026-11-29", "2026-12-16T12:00:00Z");
        MappingRow after = Fx.domain(10, 200, "2026-12-16T12:00:00Z", null);
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        Aggregator a = new Aggregator(DEC, Arrays.asList(vcpu), Fx.attribution(before, after));
        List<DetailRow> rows = runMonth(a, DEC, d -> Arrays.asList(Fx.vm(d, "vm1", 10, 2, 4096, 24)));
        for (DetailRow r : rows) {
            long expected = r.getDay().getDayOfMonth() <= 16 ? 100 : 200;
            assertEquals("day " + r.getDay(), expected, (long) r.getHaloClientId());
        }
    }

    @Test
    public void partialMonthResourcesAreWeightedByHours() {
        MappingRow m = Fx.domain(10, 100, "2026-11-29", null);
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        Sku backup = Fx.sku(2, Sku.Source.BACKUP_GB, Sku.Model.METERED, Sku.Rounding.ROUND2, 572);
        Aggregator a = new Aggregator(DEC, Arrays.asList(vcpu, backup), Fx.attribution(m));
        List<DetailRow> detail = runMonth(a, DEC, d -> {
            int day = LocalDate.parse(d).getDayOfMonth();
            List<UsageRow> out = new ArrayList<>();
            if (day >= 20) {
                // created on the 20th at noon: 12 hours that day, 24 after
                out.add(Fx.vm(d, "vm1", 10, 2, 4096, day == 20 ? 12 : 24));
            }
            // 100 GiB of backup for the whole month, except a 6 hour day on the 1st
            out.add(Fx.backup(d, "vm9", 10, 100, day == 1 ? 6 : 24));
            return out;
        });
        List<ClientSkuQty> q = a.clientQuantities();
        // subscription: the quantity on the last day, whole vCPU
        assertEquals(0, Fx.find(q, 100, 1).getProposedQty().compareTo(new BigDecimal("2")));
        // metered: 100 GiB x (30 + 6/24) / 31 = 97.5806
        assertEquals("97.58", Fx.find(q, 100, 2).getProposedQty().toPlainString());
        // the 20th counts 12 hours of 2 vCPU: one vCPU that day, and nothing before it
        BigDecimal day20 = BigDecimal.ZERO;
        for (DetailRow d : detail) {
            if (d.getSkuMapId() == 1 && d.getDay().getDayOfMonth() == 20) {
                day20 = day20.add(d.getQuantity());
            }
            assertTrue(d.getSkuMapId() != 1 || d.getDay().getDayOfMonth() >= 20);
        }
        assertEquals(0, day20.compareTo(BigDecimal.ONE));
    }

    @Test
    public void usageDaysAreGmtDaysNotAwstDays() {
        // 16:30 GMT on 30 Nov is 00:30 AWST on 1 Dec: it is still the 30 Nov usage day (P5)
        UsageRow r = Fx.vm("2026-11-30", "vm1", 10, 1, 1024, 24).setStart(java.time.Instant.parse("2026-11-30T16:30:00Z"));
        assertEquals(LocalDate.parse("2026-11-30"), r.day());
        // the service period of December is 08:00 AWST 1 Dec to 08:00 AWST 1 Jan
        assertEquals("1 Dec 2026 08:00 AWST", DEC.awstStartLabel());
        assertEquals("1 Jan 2027 08:00 AWST", DEC.awstEndLabel());
        assertEquals(java.time.Instant.parse("2026-12-01T00:00:00Z"), DEC.startUtc());
        assertEquals(java.time.Instant.parse("2027-01-01T00:00:00Z"), DEC.endUtc());
        assertEquals(31, DEC.days());
        // a row of 30 Nov handed to the December aggregator for 1 Dec is refused, and so is a day outside the month
        Aggregator a = new Aggregator(DEC, Arrays.asList(Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565)), Fx.attribution());
        try {
            a.addDay(LocalDate.parse("2026-12-01"), Arrays.asList(r));
            org.junit.Assert.fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("2026-11-30"));
        }
        try {
            a.addDay(LocalDate.parse("2026-11-30"), new ArrayList<>());
            org.junit.Assert.fail("expected a refusal");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("outside period"));
        }
        // the period a clock in AWST belongs to: 00:30 AWST on 1 Jan is still December's neighbour, the run is for December
        assertEquals("2026-12", Period.previousMonth(java.time.Instant.parse("2026-12-31T16:30:00Z")).id());
        assertEquals("2026-11", Period.previousMonth(java.time.Instant.parse("2026-12-31T15:59:00Z")).id());
    }

    @Test
    public void nothingIsDroppedSilently() {
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        MappingRow customer = Fx.domain(10, 100, "2026-11-29", null);
        MappingRow nb = Fx.domain(11, 300, "2026-11-29", null).setBillable(false);
        MappingRow internal = Fx.vmRow("pbx1", 12, ServiceClass.INTERNAL, false, "2026-11-29");
        MappingRow managed = Fx.vmRow("ctr", 3106, ServiceClass.MANAGED_SERVICE, true, "2026-11-29");
        Aggregator a = new Aggregator(DEC, Arrays.asList(vcpu), Fx.attribution(customer, nb, internal, managed));
        LocalDate d = LocalDate.parse("2026-12-31");
        List<UsageRow> rows = Arrays.asList(Fx.vm("2026-12-31", "vmA", 10, 4, 4096, 24), Fx.vm("2026-12-31", "vmB", 11, 2, 4096, 24),
                Fx.vm("2026-12-31", "pbx1", 10, 8, 4096, 24), Fx.vm("2026-12-31", "ctr", 10, 2, 4096, 24), Fx.vm("2026-12-31", "vmC", 99, 6, 4096, 24),
                // a usage type no SKU consumes
                new UsageRow().setUsageType(UsageRow.NETWORK_BYTES_SENT).setStart(Fx.at("2026-12-31")).setHours(1).setResourceType("Usage4").setResourceUuid("x").setDomainId(10L));
        List<DetailRow> out = a.addDay(d, rows);
        assertEquals(5, out.size());
        java.util.Map<String, String> reasons = new java.util.HashMap<>();
        for (DetailRow r : out) {
            reasons.put(r.getResourceUuid(), String.valueOf(r.getExcludedReason()));
        }
        assertEquals("null", reasons.get("vmA"));
        assertEquals("not-billable", reasons.get("vmB"));
        assertEquals("class:internal", reasons.get("pbx1"));
        assertEquals("class:managed-service", reasons.get("ctr"));
        assertEquals("unmapped", reasons.get("vmC"));
        // only vmA is billed
        List<ClientSkuQty> q = a.clientQuantities();
        assertEquals(1, q.size());
        assertEquals(100L, q.get(0).getHaloClientId());
        // the unmapped usage is itemised per domain, and the unconsumed usage type is counted
        assertEquals(1, a.getUnmapped().size());
        assertEquals(1, a.getUnmapped().get("d99").getResourceCount());
        assertEquals(1L, (long) a.getUnskuedTypes().get(UsageRow.NETWORK_BYTES_SENT));
        assertNotNull(a.getExcludedUnitDays().get("class:internal"));
        assertNull(a.getExcludedUnitDays().get("unmapped"));
    }

    @Test
    public void twoDomainsOfOneClientAggregateAndResourceRowsOverrideTheDomain() {
        MappingRow d10 = Fx.domain(10, 716, "2026-11-29", null);
        MappingRow d11 = Fx.domain(11, 716, "2026-11-29", null);
        // a VM that lives in domain 10 but is mapped to another client from the 10th of December
        MappingRow moved = Fx.vmRow("vmM", 900, ServiceClass.CUSTOMER, true, "2026-12-10");
        Sku ram = Fx.sku(1, Sku.Source.RAM_GB, Sku.Model.SUBSCRIPTION, Sku.Rounding.ROUND2, 566);
        Aggregator a = new Aggregator(DEC, Arrays.asList(ram), Fx.attribution(d10, d11, moved));
        runMonth(a, DEC, d -> Arrays.asList(Fx.vm(d, "vmA", 10, 2, 4096, 24), Fx.vm(d, "vmB", 11, 2, 8192, 24), Fx.vm(d, "vmM", 10, 2, 2048, 24)));
        List<ClientSkuQty> q = a.clientQuantities();
        // client 716 on the last day: 4 GB + 8 GB (the moved VM is no longer theirs)
        assertEquals("12", Fx.find(q, 716, 1).getProposedQty().stripTrailingZeros().toPlainString());
        assertEquals("2", Fx.find(q, 900, 1).getProposedQty().stripTrailingZeros().toPlainString());
    }

    @Test
    public void splaHonoursTheMinimumAndTheOverride() {
        MappingRow m = Fx.domain(10, 100, "2026-11-29", null);
        Sku spla = Fx.sku(1, Sku.Source.SPLA_VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 568);
        Aggregator a = new Aggregator(DEC, Arrays.asList(spla), Fx.attribution(m));
        LocalDate last = DEC.lastDay();
        List<UsageRow> rows = Arrays.asList(
                Fx.vm("2026-12-31", "win2", 10, 2, 4096, 24).setWindows(true),
                Fx.vm("2026-12-31", "win12", 10, 12, 4096, 24).setWindows(true),
                Fx.vm("2026-12-31", "linux", 10, 4, 4096, 24).setWindows(false),
                Fx.vm("2026-12-31", "forced", 10, 4, 4096, 24).setWindows(false).setSplaOverride(true),
                Fx.vm("2026-12-31", "off", 10, 4, 4096, 24).setWindows(true).setSplaOverride(false));
        a.addDay(last, rows);
        // 8 (2 vCPU raised to the minimum) + 12 + 8 (forced, 4 raised to 8) = 28
        assertEquals("28", Fx.find(a.clientQuantities(), 100, 1).getLastDayQty().stripTrailingZeros().toPlainString());
    }

    @Test
    public void ceilingIgnoresFloatingPointNoiseAndSkuWindowsApply() {
        Sku s = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        assertEquals("4", Meters.round(s, new BigDecimal("4.00001")).toPlainString());
        assertEquals("5", Meters.round(s, new BigDecimal("4.01")).toPlainString());
        // 23.999999 hours of 4 vCPU is 4 vCPU, not 5
        assertEquals("4", Meters.round(s, Meters.quantity(s, Fx.vm("2026-12-31", "v", 10, 4, 1024, 23.999999))).toPlainString());
        Sku later = Fx.sku(2, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565).setValidFrom(Fx.at("2026-12-16"));
        assertTrue(!later.appliesOn(LocalDate.parse("2026-12-15")) && later.appliesOn(LocalDate.parse("2026-12-16")));
        later.setEnabled(false);
        assertTrue(!later.appliesOn(LocalDate.parse("2026-12-20")));
    }

    @Test
    public void aMonthToDateIsOnlyForPreviews() {
        Period nov = Period.toDate("2026-11", LocalDate.parse("2026-11-27"));
        assertEquals(LocalDate.parse("2026-11-27"), nov.lastDay());
        assertEquals(27, nov.days());
        assertTrue(nov.describe().startsWith("PARTIAL month, preview only"));
        assertEquals(java.time.Instant.parse("2026-11-28T00:00:00Z"), nov.endUtc());
        MappingRow m = Fx.domain(10, 100, "2026-11-01", null);
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        Aggregator a = new Aggregator(nov, Arrays.asList(vcpu), Fx.attribution(m));
        runMonth(a, nov, d -> Arrays.asList(Fx.vm(d, "vm1", 10, 2, 1024, 24)));
        ClientSkuQty q = Fx.find(a.clientQuantities(), 100, 1);
        assertEquals("2", q.getProposedQty().toPlainString());
        assertEquals("2", q.getAverageQty().setScale(0, java.math.RoundingMode.HALF_UP).toPlainString());
        try {
            Period.toDate("2026-11", LocalDate.parse("2026-12-01"));
            org.junit.Assert.fail("through must be inside the month");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("2026-11"));
        }
    }

    @Test
    public void oneResourceIdUnderTwoOwnersIsNotMerged() {
        // usage records of several External VMs carry the same (system VM) instance id: rows with the same resource uuid but different domains belong to different clients
        MappingRow a = Fx.domain(10, 100, "2026-11-01", null);
        MappingRow b = Fx.domain(11, 200, "2026-11-01", null);
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        Aggregator agg = new Aggregator(DEC, Arrays.asList(vcpu), Fx.attribution(a, b));
        List<UsageRow> rows = Arrays.asList(Fx.vm("2026-12-31", "same-id", 10, 4, 1024, 24).setVmIdUnreliable(true), Fx.vm("2026-12-31", "same-id", 11, 2, 1024, 24).setVmIdUnreliable(true));
        List<DetailRow> out = agg.addDay(LocalDate.parse("2026-12-31"), rows);
        assertEquals(2, out.size());
        assertEquals(2L, agg.getRowsOnSystemVmIds());
        assertEquals("4", Fx.find(agg.clientQuantities(), 100, 1).getLastDayQty().stripTrailingZeros().toPlainString());
        assertEquals("2", Fx.find(agg.clientQuantities(), 200, 1).getLastDayQty().stripTrailingZeros().toPlainString());
    }

    @Test
    public void aVmWithoutCpuOrMemoryIsReportedNeverCountedAsZero() {
        MappingRow m = Fx.domain(10, 100, "2026-11-01", null);
        Sku vcpu = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
        Sku ram = Fx.sku(2, Sku.Source.RAM_GB, Sku.Model.SUBSCRIPTION, Sku.Rounding.ROUND2, 566);
        Aggregator agg = new Aggregator(DEC, Arrays.asList(vcpu, ram), Fx.attribution(m));
        UsageRow known = Fx.vm("2026-12-31", "vmA", 10, 4, 8192, 24);
        UsageRow noCpu = Fx.vm("2026-12-31", "vmB", 10, 2, 4096, 24).setCpu(null);
        UsageRow neither = Fx.vm("2026-12-31", "vmC", 10, 2, 4096, 24).setCpu(null).setMemoryMb(null);
        List<DetailRow> out = agg.addDay(LocalDate.parse("2026-12-31"), Arrays.asList(known, noCpu, neither));
        List<ClientSkuQty> q = agg.clientQuantities();
        // vmB still contributes its memory (4 GB), vmC nothing; neither is counted as a zero-size VM
        assertEquals("4", Fx.find(q, 100, 1).getLastDayQty().stripTrailingZeros().toPlainString());
        assertEquals("12", Fx.find(q, 100, 2).getLastDayQty().stripTrailingZeros().toPlainString());
        int incomplete = 0;
        for (DetailRow d : out) {
            if (Aggregator.INCOMPLETE_USAGE.equals(d.getExcludedReason())) {
                incomplete++;
            }
        }
        assertEquals(3, incomplete);
        assertEquals(2, agg.getIncomplete().get("d10").getResourceCount());
        assertEquals("3", agg.getIncomplete().get("d10").getUnitDays().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).toPlainString());
    }
}
