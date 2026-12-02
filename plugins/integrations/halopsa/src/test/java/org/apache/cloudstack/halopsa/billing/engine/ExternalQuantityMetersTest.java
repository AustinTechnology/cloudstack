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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.Kind;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MeterDef;
import org.junit.Test;

/** A quantity-only external meter (EXTERNAL/SUBSCRIPTION) through the preview: quantity only, Halo keeps the price and the text. */
public class ExternalQuantityMetersTest {
    static final Sku CORES = Fx.sku(20, Sku.Source.EXTERNAL, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 910).setMeterKey("spla.windows.core");
    static final Sku SAL = Fx.sku(21, Sku.Source.EXTERNAL, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 911).setMeterKey("spla.rds.sal");
    static final Sku PRICED_ON_QTY = Fx.sku(22, Sku.Source.EXTERNAL, Sku.Model.PRICED, Sku.Rounding.ROUND2, 912).setMeterKey("spla.windows.core");
    static final Sku QTY_ON_PRICED = Fx.sku(23, Sku.Source.EXTERNAL, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 913).setMeterKey("spla.priced");
    static final Map<Long, BigDecimal> NONE = new HashMap<>();
    static final MappingRow D7 = Fx.domain(7, 100, "2020-01-01", null);

    static PreviewBuilder.Result preview(FakeMeterSource src, List<Sku> skus, List<Claim> claims, Map<Long, RiSnapshot> ris, Map<Long, BigDecimal> lastQty, MappingRow... map) {
        return ExternalMetersTest.preview(src, skus, claims, ris, lastQty, NONE, map);
    }

    @Test
    public void aReadyClientGetsTheQuantityOnlyAndHaloKeepsPriceAndText() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "16");
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 910, 8, "12.5", 5001));
        PreviewBuilder.Result r = preview(src, Arrays.asList(CORES), Arrays.asList(new Claim(1, 100, -1, 5001, 910, 20)), ris, NONE, D7);
        PlannedLine l = ExternalMetersTest.line(r, 100, 20);
        assertEquals(Kind.QUANTITY, l.getKind());
        assertEquals(State.PLANNED, l.getState());
        assertEquals(0, new BigDecimal("16").compareTo(l.getProposedQty()));
        assertNull(l.getProposedPrice());
        assertNull(l.getDescription());
        assertEquals(0, new BigDecimal("12.5").compareTo(l.getUnitPrice()));
        assertEquals("licensing", l.getSourceKey());
        assertEquals("snap-halo:2026-12", l.getSnapshotKey());
        assertEquals(Collections.singleton(7L), l.getDomainIds());
        // the value change is the quantity change at Halo's price: (16 - 8) x 12.5
        assertEquals("100.00", r.getTotals().get("estimatedValueChangeExTax"));
        assertTrue(src.calls.contains("read:halo:2026-12"));
        assertTrue(src.calls.contains("ready:halo:2026-12:7"));
    }

    @Test
    public void aNotReadyDomainBlocksTheLineWithTheReasons() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "16");
        src.notReady.put(7L, Arrays.asList("2026-12-31 is not evaluated for domain 7"));
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 910, 8, "12.5", 5001));
        PlannedLine l = ExternalMetersTest.line(preview(src, Arrays.asList(CORES), Arrays.asList(new Claim(1, 100, -1, 5001, 910, 20)), ris, NONE, D7), 100, 20);
        assertEquals(State.BLOCKED, l.getState());
        assertNull(l.getProposedQty());
        assertTrue(l.getNote(), l.getNote().contains("not evaluated for domain 7"));
    }

    @Test
    public void onlyTheQuantityIsCompared() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "8");
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 910, 8, "12.5", 5001));
        List<Claim> claims = Arrays.asList(new Claim(1, 100, -1, 5001, 910, 20));
        // same quantity as Halo: no change, whatever the price
        assertEquals(State.NO_CHANGE, ExternalMetersTest.line(preview(src, Arrays.asList(CORES), claims, ris, NONE, D7), 100, 20).getState());
        FakeQuantitySource more = new FakeQuantitySource().qrow(7, "spla.windows.core", "10");
        // Halo's quantity was edited since the plugin last wrote (it wrote 6, Halo has 8): conflict, not overwritten
        PlannedLine c = ExternalMetersTest.line(preview(more, Arrays.asList(CORES), claims, ris, Collections.singletonMap(1L, new BigDecimal("6")), D7), 100, 20);
        assertEquals(State.CONFLICT, c.getState());
        assertTrue(c.getNote(), c.getNote().contains("Halo quantity 8"));
        // Halo equals what the plugin wrote: a normal change
        assertEquals(State.PLANNED, ExternalMetersTest.line(preview(more, Arrays.asList(CORES), claims, ris, Collections.singletonMap(1L, new BigDecimal("8")), D7), 100, 20).getState());
    }

    @Test
    public void aClaimedLineWithNoRowsGoesToZero() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource();
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 910, 8, "12.5", 5001));
        PlannedLine l = ExternalMetersTest.line(preview(src, Arrays.asList(CORES), Arrays.asList(new Claim(1, 100, -1, 5001, 910, 20)), ris, NONE, D7), 100, 20);
        assertEquals(State.PLANNED, l.getState());
        assertEquals(0, BigDecimal.ZERO.compareTo(l.getProposedQty()));
        assertNull(l.getProposedPrice());
    }

    @Test
    public void domainsOfOneClientAreSummedWithoutPricesAndUnclaimedClientsGetCandidatesOrAMissingLine() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.rds.sal", "3").qrow(8, "spla.rds.sal", "2").qrow(9, "spla.rds.sal", "4");
        // a row that carries a price anyway: the price is ignored
        src.rows.add(new BillingMeterSource.Row(8, "spla.rds.sal", new BigDecimal("1"), new BigDecimal("99"), "ignored"));
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 911, 0, "6.0", 5001));
        PreviewBuilder.Result r = preview(src, Arrays.asList(SAL), Collections.<Claim>emptyList(), ris, NONE, D7, Fx.domain(8, 100, "2020-01-01", null), Fx.domain(9, 200, "2020-01-01", null));
        ExternalQty q = null;
        for (ExternalQty e : r.getExternal().getQuantities()) {
            if (e.getHaloClientId() == 100) {
                q = e;
            }
        }
        assertEquals(0, new BigDecimal("6").compareTo(q.getQty()));
        assertNull(q.getUnitPrice());
        assertNull(q.getDescription());
        assertTrue(q.isQuantityOnly());
        assertEquals(new HashSet<>(Arrays.asList(7L, 8L)), q.getDomainIds());
        // client 100 has an unclaimed candidate line, client 200 has none: a person adds it
        PlannedLine cand = ExternalMetersTest.line(r, 100, 21);
        assertEquals(State.UNCLAIMED, cand.getState());
        assertEquals(Kind.QUANTITY, cand.getKind());
        assertEquals(State.MISSING_LINE, ExternalMetersTest.line(r, 200, 21).getState());
    }

    @Test
    public void aMeterOfTheWrongKindBlocksInsteadOfWritingAPriceOrZero() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "16");
        src.rows.add(BillingMeterSource.Row.quantity(7, "spla.priced", new BigDecimal("1")));
        Map<Long, RiSnapshot> ris = new HashMap<>();
        ris.put(-1L, ExternalMetersTest.ri(-1, 100, 912, 0, "1.0", 5001, 913, 0, "1.0", 5002));
        List<Claim> claims = Arrays.asList(new Claim(1, 100, -1, 5001, 912, 22), new Claim(2, 100, -1, 5002, 913, 23));
        PreviewBuilder.Result r = preview(src, Arrays.asList(PRICED_ON_QTY, QTY_ON_PRICED), claims, ris, NONE, D7);
        PlannedLine a = ExternalMetersTest.line(r, 100, 22);
        assertEquals(State.BLOCKED, a.getState());
        assertTrue(a.getNote(), a.getNote().contains("is QUANTITY") && a.getNote().contains("model subscription"));
        PlannedLine b = ExternalMetersTest.line(r, 100, 23);
        assertEquals(State.BLOCKED, b.getState());
        assertTrue(b.getNote(), b.getNote().contains("is PRICED") && b.getNote().contains("model priced"));
    }

    @Test
    public void aPricedMeterRowWithoutAPriceBlocks() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource();
        src.rows.add(BillingMeterSource.Row.quantity(7, "spla.priced", new BigDecimal("1")));
        Sku priced = Fx.sku(24, Sku.Source.EXTERNAL, Sku.Model.PRICED, Sku.Rounding.ROUND2, 914).setMeterKey("spla.priced");
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 914, 0, "1.0", 5001));
        PlannedLine l = ExternalMetersTest.line(preview(src, Arrays.asList(priced), Arrays.asList(new Claim(1, 100, -1, 5001, 914, 24)), ris, NONE, D7), 100, 24);
        assertEquals(State.BLOCKED, l.getState());
        assertTrue(l.getNote(), l.getNote().contains("without a unit price"));
    }

    @Test
    public void withoutARegisteredSourceAClaimedQuantityLineIsBlocked() throws Exception {
        Map<Long, RiSnapshot> ris = Collections.singletonMap(-1L, ExternalMetersTest.ri(-1, 100, 910, 8, "12.5", 5001));
        PlannedLine l = ExternalMetersTest.line(preview(null, Arrays.asList(CORES), Arrays.asList(new Claim(1, 100, -1, 5001, 910, 20)), ris, NONE, D7), 100, 20);
        assertEquals(State.BLOCKED, l.getState());
        assertEquals(Kind.QUANTITY, l.getKind());
        assertTrue(l.getNote(), l.getNote().contains("no source is registered for meter spla.windows.core"));
    }

    @Test
    public void theExistingConstructorStaysPriced() {
        assertEquals(MeterDef.Kind.PRICED, new MeterDef("voice.calls", "Calls").kind());
        assertEquals(MeterDef.Kind.QUANTITY, new MeterDef("x", null, MeterDef.Kind.QUANTITY).kind());
    }
}
