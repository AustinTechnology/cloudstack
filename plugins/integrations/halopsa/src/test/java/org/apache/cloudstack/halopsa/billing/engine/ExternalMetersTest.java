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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.Kind;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;
import org.apache.cloudstack.halopsa.core.mapping.MappingResolver;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** External priced meters through the preview: ready lines, blocked lines, the price conflict rule, zero lines, summing, exclusions. */
public class ExternalMetersTest {
    static final Period DEC = Period.of("2026-12");
    static final Instant NOW = Instant.parse("2027-01-01T02:00:00Z");
    static final Sku CALLS = Fx.sku(10, Sku.Source.EXTERNAL, Sku.Model.PRICED, Sku.Rounding.ROUND2, 900).setMeterKey("voice.calls");
    static final Sku DID = Fx.sku(11, Sku.Source.EXTERNAL, Sku.Model.PRICED, Sku.Rounding.ROUND2, 901).setMeterKey("voice.did.fnn");
    static final Sku VCPU = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);

    /** A recurring invoice of client 100 with one line per (item, qty, price, line id). */
    static RiSnapshot ri(long id, long client, Object... itemQtyPriceLine) throws Exception {
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < itemQtyPriceLine.length; i += 4) {
            lines.append(i == 0 ? "" : ",").append("{\"id\":").append(itemQtyPriceLine[i + 3]).append(",\"_itemid\":").append(itemQtyPriceLine[i]).append(",\"qty_order\":")
                    .append(itemQtyPriceLine[i + 1]).append(",\"unit_price\":").append(itemQtyPriceLine[i + 2]).append(",\"item_quantity_decimal_places\":0,\"item_name\":\"item\"}");
        }
        String json = "{\"id\":" + id + ",\"client_id\":" + client + ",\"disabled\":false,\"enddate\":\"2099-12-31T00:00:00\",\"nextcreationdate\":\"2027-01-31T16:00:00\","
                + "\"most_recent_invoice_id\":0,\"lines\":[" + lines + "]}";
        return RiSnapshot.parse(new ObjectMapper().readTree(json));
    }

    static DomainAttribution domains(MappingRow... rows) {
        List<MappingRow> list = Arrays.asList(rows);
        return new DomainAttribution() {
            @Override
            public Optional<Resolution> resolve(long domainId, Instant at) {
                return MappingResolver.resolve(list, new ResourceRef("Domain", String.valueOf(domainId), domainId, 0), Collections.singletonList(domainId), at).map(Resolution::new);
            }

            @Override
            public Set<Long> domainsOf(long client, Instant at) {
                Set<Long> out = new HashSet<>();
                for (MappingRow r : list) {
                    if (r.getHaloClientId() == client) {
                        out.add(r.getDomainId());
                    }
                }
                return out;
            }
        };
    }

    static PreviewBuilder.Result preview(FakeMeterSource src, List<Sku> skus, List<Claim> claims, Map<Long, RiSnapshot> ris, Map<Long, BigDecimal> lastQty, Map<Long, BigDecimal> lastPrice,
            MappingRow... map) {
        Map<Long, List<RiSnapshot>> byClient = new HashMap<>();
        for (RiSnapshot r : ris.values()) {
            byClient.computeIfAbsent(r.getClientId(), k -> new ArrayList<>()).add(r);
        }
        LinePlanner.Input in = new LinePlanner.Input().now(NOW).claims(claims).invoicesByClient(byClient).lastWrittenByClaim(lastQty).lastWrittenPriceByClaim(lastPrice);
        return PreviewBuilder.build(DEC, skus, d -> Collections.<UsageRow>emptyList(), Fx.attribution(), null, in, src == null ? Collections.<BillingMeterSource>emptyList()
                : Collections.<BillingMeterSource>singletonList(src), domains(map));
    }

    static PlannedLine line(PreviewBuilder.Result r, long client, long sku) {
        for (PlannedLine l : r.getLines()) {
            if (l.getHaloClientId() == client && l.getSkuMapId() == sku) {
                return l;
            }
        }
        return null;
    }

    static final Map<Long, BigDecimal> NONE = new HashMap<>();

    @Test
    public void aReadyClientGetsQuantityPriceAndDescription() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.calls", "1", "123.45", "412 calls, 31:07:45");
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ri(-1, 100, 900, 1, "0.0", 5001));
        PreviewBuilder.Result r = preview(src, Arrays.asList(CALLS), Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10)), ris, NONE, NONE, Fx.domain(7, 100, "2020-01-01", null));
        PlannedLine l = line(r, 100, 10);
        assertEquals(Kind.PRICED, l.getKind());
        assertEquals(State.PLANNED, l.getState());
        assertEquals(0, new BigDecimal("1").compareTo(l.getProposedQty()));
        assertEquals(0, new BigDecimal("123.45").compareTo(l.getProposedPrice()));
        assertEquals("412 calls, 31:07:45", l.getDescription());
        assertEquals("voice", l.getSourceKey());
        assertEquals("snap-halo:2026-12", l.getSnapshotKey());
        assertEquals(Collections.singleton(7L), l.getDomainIds());
        assertEquals("123.45", l.estimatedValue().toPlainString());
        assertEquals("123.45", r.getTotals().get("estimatedValueChangeExTax"));
        assertTrue(src.calls.contains("read:halo:2026-12"));
        assertTrue(src.calls.contains("ready:halo:2026-12:7"));
    }

    @Test
    public void aClientWhoseDomainIsNotReadyIsBlockedAndCloudStackLinesAreUnaffected() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.calls", "1", "50.00", "x").row(8, "voice.calls", "1", "10.00", "y");
        src.notReady.put(7L, Arrays.asList("CDR export not complete through 2026-12-31", "4 calls without a category"));
        Map<Long, RiSnapshot> ris = new HashMap<>();
        ris.put(-1L, ri(-1, 100, 900, 1, "0.0", 5001, 565, 2, "10.0", 5002));
        ris.put(-2L, ri(-2, 200, 900, 1, "0.0", 6001));
        List<Claim> claims = Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10), new Claim(2, 100, -1, 5002, 565, 1), new Claim(3, 200, -2, 6001, 900, 10));
        PreviewBuilder.Result r = preview(src, Arrays.asList(CALLS, VCPU), claims, ris, NONE, NONE, Fx.domain(7, 100, "2020-01-01", null), Fx.domain(8, 200, "2020-01-01", null));
        PlannedLine blocked = line(r, 100, 10);
        assertEquals(State.BLOCKED, blocked.getState());
        assertNull(blocked.getProposedPrice());
        assertTrue(blocked.getNote(), blocked.getNote().contains("CDR export not complete through 2026-12-31") && blocked.getNote().contains("4 calls without a category"));
        assertEquals(State.PLANNED, line(r, 200, 10).getState());
        // the CloudStack line of the blocked client: no usage, so it goes to 0 as before
        assertEquals(State.PLANNED, line(r, 100, 1).getState());
        assertEquals(Kind.QUANTITY, line(r, 100, 1).getKind());
        @SuppressWarnings("unchecked")
        Map<String, Integer> states = (Map<String, Integer>) r.getTotals().get("lineStates");
        assertEquals(Integer.valueOf(1), states.get("blocked"));
    }

    @Test
    public void aChangedHaloPriceOrQuantityIsAConflictNotOverwritten() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.calls", "1", "60.00", "d");
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ri(-1, 100, 900, 1, "55.0", 5001));
        List<Claim> claims = Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10));
        MappingRow m = Fx.domain(7, 100, "2020-01-01", null);
        Map<Long, BigDecimal> q = Collections.singletonMap(1L, BigDecimal.ONE);
        // the plugin last wrote 50.00, Halo now says 55.0
        PlannedLine price = line(preview(src, Arrays.asList(CALLS), claims, ris, q, Collections.singletonMap(1L, new BigDecimal("50.00")), m), 100, 10);
        assertEquals(State.CONFLICT, price.getState());
        assertTrue(price.getNote(), price.getNote().contains("unit price 55"));
        // the quantity was edited: last wrote 2
        PlannedLine qty = line(preview(src, Arrays.asList(CALLS), claims, ris, Collections.singletonMap(1L, new BigDecimal("2")), Collections.singletonMap(1L, new BigDecimal("55")), m), 100, 10);
        assertEquals(State.CONFLICT, qty.getState());
        assertTrue(qty.getNote().contains("quantity"));
        // Halo equals what the plugin wrote: a normal change
        assertEquals(State.PLANNED, line(preview(src, Arrays.asList(CALLS), claims, ris, q, Collections.singletonMap(1L, new BigDecimal("55")), m), 100, 10).getState());
    }

    @Test
    public void sameQuantityAndPriceIsNoChange() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.did.fnn", "12", "5.00", "12 numbers");
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ri(-1, 100, 901, 12, "5.00", 5001));
        PlannedLine l = line(preview(src, Arrays.asList(DID), Arrays.asList(new Claim(1, 100, -1, 5001, 901, 11)), ris, NONE, NONE, Fx.domain(7, 100, "2020-01-01", null)), 100, 11);
        assertEquals(State.NO_CHANGE, l.getState());
    }

    @Test
    public void aClaimedLineWithNoRowsGoesToZeroSoLastMonthIsNeverRebilled() throws Exception {
        FakeMeterSource src = new FakeMeterSource();
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ri(-1, 100, 900, 1, "88.0", 5001));
        PlannedLine l = line(preview(src, Arrays.asList(CALLS), Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10)), ris, NONE, NONE, Fx.domain(7, 100, "2020-01-01", null)), 100, 10);
        assertEquals(State.PLANNED, l.getState());
        assertEquals(0, BigDecimal.ZERO.compareTo(l.getProposedQty()));
        assertEquals(0, BigDecimal.ZERO.compareTo(l.getProposedPrice()));
        assertEquals("no charges this period", l.getDescription());
    }

    @Test
    public void domainsOfOneClientAreSummedAndInternalOrUnmappedRowsAreSetAside() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.did.fnn", "3", "5.00", "3 numbers").row(8, "voice.did.fnn", "2", "5.00", "2 numbers")
                .row(9, "voice.calls", "1", "10.00", "internal").row(99, "voice.calls", "1", "10.00", "unmapped").row(7, "voice.unknown", "1", "1", "z");
        MappingRow internal = Fx.domain(9, 300, "2020-01-01", null).setServiceClass(ServiceClass.INTERNAL);
        PreviewBuilder.Result r = preview(src, Arrays.asList(CALLS, DID), Collections.<Claim>emptyList(), Collections.<Long, RiSnapshot>emptyMap(), NONE, NONE,
                Fx.domain(7, 100, "2020-01-01", null), Fx.domain(8, 100, "2020-01-01", null), internal);
        ExternalQty q = null;
        for (ExternalQty e : r.getExternal().getQuantities()) {
            if (e.getHaloClientId() == 100 && e.getSku().getId() == 11) {
                q = e;
            }
        }
        assertEquals(0, new BigDecimal("5").compareTo(q.getQty()));
        assertEquals(0, new BigDecimal("5.00").compareTo(q.getUnitPrice()));
        assertEquals("3 numbers; 2 numbers", q.getDescription());
        assertEquals(new HashSet<>(Arrays.asList(7L, 8L)), q.getDomainIds());
        assertEquals(Integer.valueOf(1), r.getExternal().getUnmappedDomains().get("99"));
        assertEquals(Integer.valueOf(1), r.getExternal().getExcludedRows().get("class-internal"));
        assertTrue(r.getExternal().getMetersWithoutSku().contains("voice.unknown"));
        // no claim, no Halo line: shown as a missing line for a person to add
        assertEquals(State.MISSING_LINE, line(r, 100, 11).getState());
    }

    @Test
    public void differentPricesBecomeQuantityOneAtTheExactTotal() {
        List<BillingMeterSource.Row> rows = Arrays.asList(new BillingMeterSource.Row(7, "voice.did.fnn", new BigDecimal("2"), new BigDecimal("5.00"), "2 numbers"),
                new BillingMeterSource.Row(8, "voice.did.fnn", new BigDecimal("1"), new BigDecimal("7.50"), "1 number"));
        ExternalQty q = ExternalMeters.combine(100, "c", DID, "voice", "k", new HashSet<>(Arrays.asList(7L, 8L)), rows);
        assertEquals(0, BigDecimal.ONE.compareTo(q.getQty()));
        assertEquals(0, new BigDecimal("17.50").compareTo(q.getUnitPrice()));
    }

    @Test
    public void withoutARegisteredSourceClaimedExternalLinesAreBlocked() throws Exception {
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ri(-1, 100, 900, 1, "0.0", 5001));
        PlannedLine l = line(preview(null, Arrays.asList(CALLS), Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10)), ris, NONE, NONE, Fx.domain(7, 100, "2020-01-01", null)), 100, 10);
        assertEquals(State.BLOCKED, l.getState());
        assertTrue(l.getNote(), l.getNote().contains("no source is registered for meter voice.calls"));
    }

    @Test
    public void aSourceThatThrowsOnReadBlocksItsClientsInsteadOfFailingTheRun() throws Exception {
        FakeMeterSource src = new FakeMeterSource() {
            @Override
            public Snapshot read(org.apache.cloudstack.halopsa.spi.BillingPeriod p) {
                throw new IllegalStateException("db down");
            }
        };
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ri(-1, 100, 900, 1, "0.0", 5001));
        PlannedLine l = line(preview(src, Arrays.asList(CALLS), Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10)), ris, NONE, NONE, Fx.domain(7, 100, "2020-01-01", null)), 100, 10);
        assertEquals(State.BLOCKED, l.getState());
        assertTrue(l.getNote().contains("db down"));
    }

    @Test
    public void theBillingPeriodIsHalosOwn() {
        org.apache.cloudstack.halopsa.spi.BillingPeriod p = ExternalMeters.billingPeriod(DEC);
        assertEquals("halo:2026-12", p.key());
        assertEquals(DEC.startUtc(), p.from());
        assertEquals(DEC.endUtc(), p.to());
        assertEquals(java.time.LocalDate.parse("2026-12-01").atStartOfDay().toInstant(ZoneOffset.UTC), p.from());
    }
}
