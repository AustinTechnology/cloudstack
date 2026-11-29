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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.Kind;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Matching quantities with Halo lines: preview states, conflicts, lateness, unclaimed candidates, adjustments and corrections. */
public class LinePlannerTest {
    private static final Instant NOW = Instant.parse("2027-01-01T02:00:00Z");
    private static final Sku VCPU = Fx.sku(1, Sku.Source.VCPU, Sku.Model.SUBSCRIPTION, Sku.Rounding.CEIL, 565);
    private static final Sku BACKUP = Fx.sku(2, Sku.Source.BACKUP_GB, Sku.Model.METERED, Sku.Rounding.ROUND2, 572);

    private static RiSnapshot ri(long id, long client, String nextCreation, Object... itemQty) throws Exception {
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < itemQty.length; i += 3) {
            lines.append(i == 0 ? "" : ",").append("{\"id\":").append(itemQty[i + 2]).append(",\"_itemid\":").append(itemQty[i]).append(",\"qty_order\":").append(itemQty[i + 1])
                    .append(",\"unit_price\":10.0,\"item_quantity_decimal_places\":0,\"item_name\":\"item\"}");
        }
        String json = "{\"id\":" + id + ",\"client_id\":" + client + ",\"disabled\":false,\"enddate\":\"2099-12-31T00:00:00\",\"nextcreationdate\":\"" + nextCreation
                + "\",\"most_recent_invoice_id\":0,\"lines\":[" + lines + "]}";
        return RiSnapshot.parse(new ObjectMapper().readTree(json));
    }

    private static ClientSkuQty qty(long client, Sku sku, String last, String avg) {
        return new ClientSkuQty(client, "Client " + client, sku, new BigDecimal(last), new BigDecimal(avg), Collections.<Long>emptySet());
    }

    private static LinePlanner.Input input(List<ClientSkuQty> q, List<Claim> claims, Map<Long, List<RiSnapshot>> ris) {
        Map<Long, Sku> skus = new HashMap<>();
        skus.put(1L, VCPU);
        skus.put(2L, BACKUP);
        return new LinePlanner.Input().now(NOW).quantities(q).claims(claims).invoicesByClient(ris).skusById(skus);
    }

    private static PlannedLine first(List<PlannedLine> l, Kind k) {
        for (PlannedLine p : l) {
            if (p.getKind() == k) {
                return p;
            }
        }
        return null;
    }

    @Test
    public void claimedLinesArePlannedOrUnchanged() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 565, 6, 9001, 572, 50, 9002)));
        List<Claim> claims = Arrays.asList(new Claim(1, 100, -5, 9001, 565, 1), new Claim(2, 100, -5, 9002, 572, 2));
        List<PlannedLine> out = LinePlanner.plan(input(Arrays.asList(qty(100, VCPU, "8", "7.5"), qty(100, BACKUP, "0", "50")), claims, ris));
        PlannedLine v = first(out, Kind.QUANTITY);
        assertEquals(State.PLANNED, v.getState());
        assertEquals("6", v.getHaloQty().stripTrailingZeros().toPlainString());
        assertEquals("8", v.getProposedQty().toPlainString());
        // the metered line carries the average, equal to Halo's 50: no change
        PlannedLine m = first(out, Kind.METERED);
        assertEquals(State.NO_CHANGE, m.getState());
        assertEquals("50.00", m.getProposedQty().toPlainString());
        // the quantity line also shows the month's pro-rata difference (7.50 average against 6 billed), never written
        PlannedLine adj = first(out, Kind.ADJUSTMENT);
        assertEquals("1.5", adj.getProposedQty().stripTrailingZeros().toPlainString());
        assertEquals(State.MANUAL, adj.getState());
        assertTrue(!State.MANUAL.isOpen());
    }

    @Test
    public void aLineEditedInHaloIsAConflictAndNeverOverwritten() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 565, 7, 9001)));
        Map<Long, BigDecimal> last = new HashMap<>();
        last.put(1L, new BigDecimal("6"));
        LinePlanner.Input in = input(Arrays.asList(qty(100, VCPU, "8", "8")), Arrays.asList(new Claim(1, 100, -5, 9001, 565, 1)), ris).lastWrittenByClaim(last);
        PlannedLine p = first(LinePlanner.plan(in), Kind.QUANTITY);
        assertEquals(State.CONFLICT, p.getState());
        assertTrue(p.getNote().contains("edited in Halo"));
    }

    @Test
    public void aRecurringInvoiceAboutToGenerateIsLate() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        // generates 30 minutes after the run
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-01T02:30:00", 565, 6, 9001)));
        PlannedLine p = first(LinePlanner.plan(input(Arrays.asList(qty(100, VCPU, "8", "8")), Arrays.asList(new Claim(1, 100, -5, 9001, 565, 1)), ris)), Kind.QUANTITY);
        assertEquals(State.LATE, p.getState());
        // an invoice already sent is late too
        RiSnapshot sent = ri(-6, 100, "2027-01-31T16:00:00", 565, 6, 9005);
        sent.setLatestInvoiceSent(true);
        ris.put(100L, Arrays.asList(sent));
        p = first(LinePlanner.plan(input(Arrays.asList(qty(100, VCPU, "8", "8")), Arrays.asList(new Claim(2, 100, -6, 9005, 565, 1)), ris)), Kind.QUANTITY);
        assertEquals(State.LATE, p.getState());
    }

    @Test
    public void unclaimedCandidatesAndMissingLinesAreReportedNotWritten() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 565, 6, 9001), ri(-6, 100, "2027-01-31T16:00:00", 565, 3, 9003)));
        List<PlannedLine> out = LinePlanner.plan(input(Arrays.asList(qty(100, VCPU, "8", "8"), qty(100, BACKUP, "0", "20"), qty(300, VCPU, "2", "2")), new ArrayList<Claim>(), ris));
        int unclaimed = 0;
        for (PlannedLine p : out) {
            if (p.getKind() == Kind.QUANTITY && p.getHaloClientId() == 100 && p.getSkuMapId() == 1) {
                assertEquals(State.UNCLAIMED, p.getState());
                assertTrue(p.getNote().contains("2 candidate lines"));
                unclaimed++;
            }
            if (p.getKind() == Kind.METERED && p.getHaloClientId() == 100) {
                // there is no backup line at all on the client's invoices
                assertEquals(State.MISSING_LINE, p.getState());
                assertEquals("20.00", p.getProposedQty().toPlainString());
            }
            if (p.getHaloClientId() == 300) {
                assertEquals(State.MISSING_LINE, p.getState());
            }
        }
        assertEquals(2, unclaimed);
    }

    @Test
    public void aPinnedInvoiceNarrowsTheCandidates() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 565, 6, 9001), ri(-6, 100, "2027-01-31T16:00:00", 565, 3, 9003)));
        ClientSkuQty q = new ClientSkuQty(100, "Client 100", VCPU, new BigDecimal("8"), new BigDecimal("8"), new HashSet<>(Arrays.asList(-6L)));
        List<PlannedLine> out = LinePlanner.plan(input(Arrays.asList(q), new ArrayList<Claim>(), ris));
        PlannedLine p = first(out, Kind.QUANTITY);
        assertEquals(-6L, (long) p.getRecurringInvoiceId());
    }

    @Test
    public void aClientWithNoUsageGetsAnExplicitZeroOnItsClaimedLine() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 565, 6, 9001)));
        LinePlanner.Input in = input(new ArrayList<ClientSkuQty>(), Arrays.asList(new Claim(1, 100, -5, 9001, 565, 1)), ris);
        PlannedLine p = first(LinePlanner.plan(in), Kind.QUANTITY);
        assertEquals(State.PLANNED, p.getState());
        assertEquals("0", p.getProposedQty().toPlainString());
        assertTrue(p.getNote().contains("never deleted"));
    }

    @Test
    public void aClaimedLineThatVanishedIsMissingAndDecimalsAreNoted() throws Exception {
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 572, 40, 9002)));
        List<PlannedLine> out = LinePlanner.plan(input(Arrays.asList(qty(100, VCPU, "8", "8"), qty(100, BACKUP, "0", "50.55")),
                Arrays.asList(new Claim(1, 100, -5, 9999, 565, 1), new Claim(2, 100, -5, 9002, 572, 2)), ris));
        for (PlannedLine p : out) {
            if (p.getSkuMapId() == 1) {
                assertEquals(State.MISSING_LINE, p.getState());
            } else if (p.getKind() == Kind.METERED) {
                assertEquals(State.PLANNED, p.getState());
                assertTrue(p.getNote(), p.getNote().contains("0 decimal places"));
            }
        }
    }

    @Test
    public void correctionsAreTheDifferenceAndAlwaysManual() {
        List<Correction.Applied> applied = Arrays.asList(new Correction.Applied(11, 100, 1, 565, new BigDecimal("8")), new Correction.Applied(12, 300, 1, 565, new BigDecimal("2")));
        Map<Long, String> names = new HashMap<>();
        names.put(300L, "Client 300");
        // client 100 now needs 10 (late usage), client 300 now needs nothing (a mapping was voided), client 400 is new
        List<PlannedLine> out = Correction.diff(applied, Arrays.asList(qty(100, VCPU, "10", "10"), qty(400, VCPU, "3", "3")), names);
        assertEquals(3, out.size());
        for (PlannedLine p : out) {
            assertEquals(State.MANUAL, p.getState());
            assertEquals(Kind.CORRECTION, p.getKind());
            if (p.getHaloClientId() == 100) {
                assertEquals("2", p.getProposedQty().toPlainString());
                assertEquals(11L, (long) p.getCorrectionOfLineId());
            } else if (p.getHaloClientId() == 300) {
                assertEquals("-2", p.getProposedQty().toPlainString());
            } else {
                assertEquals("3", p.getProposedQty().toPlainString());
                assertNull(p.getCorrectionOfLineId());
            }
        }
        // an unchanged client produces no correction line
        assertTrue(Correction.diff(applied.subList(0, 1), Arrays.asList(qty(100, VCPU, "8", "8")), names).isEmpty());
    }

    @Test
    public void buildResultCountsStatesAndTotals() throws Exception {
        MappingRowHolder h = new MappingRowHolder();
        Period dec = Period.of("2026-12");
        Map<Long, List<RiSnapshot>> ris = new HashMap<>();
        ris.put(100L, Arrays.asList(ri(-5, 100, "2027-01-31T16:00:00", 565, 6, 9001)));
        LinePlanner.Input in = new LinePlanner.Input().now(NOW).claims(Arrays.asList(new Claim(1, 100, -5, 9001, 565, 1))).invoicesByClient(ris);
        List<DetailRow> sink = new ArrayList<>();
        PreviewBuilder.Result r = PreviewBuilder.build(dec, Arrays.asList(VCPU), d -> Arrays.asList(Fx.vm(d.toString(), "vm1", 10, 8, 4096, 24), Fx.vm(d.toString(), "vmX", 77, 2, 1024, 24)),
                Fx.attribution(h.row), sink::addAll, in);
        assertEquals(62, sink.size());
        assertEquals(1, r.getTotals().get("changedLines"));
        assertEquals("20.00", r.getTotals().get("estimatedValueChangeExTax"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> unmapped = (List<Map<String, Object>>) r.getTotals().get("unmapped");
        assertEquals(1, unmapped.size());
        assertEquals("d77", unmapped.get(0).get("domain"));
        @SuppressWarnings("unchecked")
        Map<String, Integer> states = (Map<String, Integer>) r.getTotals().get("lineStates");
        assertEquals(1, (int) states.get("planned"));
        assertEquals(1, (int) states.get("adjustment"));
    }

    private static final class MappingRowHolder {
        final org.apache.cloudstack.halopsa.spi.MappingRow row = Fx.domain(10, 100, "2026-11-29", null);
    }
}
