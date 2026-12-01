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
package org.apache.cloudstack.halopsa.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.billing.ApplyRunner.ExternalGroup;
import org.apache.cloudstack.halopsa.billing.engine.Claim;
import org.apache.cloudstack.halopsa.billing.engine.DomainAttribution;
import org.apache.cloudstack.halopsa.billing.engine.FakeQuantitySource;
import org.apache.cloudstack.halopsa.billing.engine.LinePlanner;
import org.apache.cloudstack.halopsa.billing.engine.Period;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.Kind;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;
import org.apache.cloudstack.halopsa.billing.engine.PreviewBuilder;
import org.apache.cloudstack.halopsa.billing.engine.RiSnapshot;
import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.billing.engine.UsageRow;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistryImpl;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** A quantity-only source end to end without a database: the real planner, then the quantity write (price and description untouched), read-back and snapshot freeze. */
public class ExternalQuantityApplyTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Period DEC = Period.of("2026-12");
    private static final Sku CORES = new Sku().setId(20).setUuid("s20").setName("cores").setSource(Sku.Source.EXTERNAL).setModel(Sku.Model.SUBSCRIPTION).setHaloItemId(910)
            .setMeterKey("spla.windows.core").setValidFrom(Instant.EPOCH);

    /** The Halo side: one recurring invoice line that a write changes only when the writer is live; an edit of price or text by the plugin would show here. */
    private static final class FakeHalo implements HaloWriter {
        final ObjectNode invoice;
        final boolean live;
        final List<String> payloads = new ArrayList<>();

        FakeHalo(boolean live, String qty, String price) throws Exception {
            this.live = live;
            this.invoice = (ObjectNode) MAPPER.readTree("{\"id\":-1,\"client_id\":100,\"disabled\":false,\"enddate\":\"2099-12-31T00:00:00\",\"nextcreationdate\":\"2027-01-31T16:00:00\","
                    + "\"most_recent_invoice_id\":0,\"lines\":[{\"id\":5001,\"_itemid\":910,\"qty_order\":" + qty + ",\"unit_price\":" + price
                    + ",\"item_quantity_decimal_places\":0,\"item_name\":\"Windows Server cores\",\"item_shortdescription\":\"hand written\"}]}");
        }

        @Override
        public HaloWriteResult submit(HaloWriteIntent intent) {
            Reconciler.Before b = intent.getReconciler().before(null);
            payloads.add(intent.getPayloadJson());
            if (b.getAction() == Reconciler.Before.Action.NO_CHANGE) {
                return new HaloWriteResult(1, "u", OutboxState.no_change, null, b.getSummary());
            }
            if (!live) {
                return new HaloWriteResult(1, "u", OutboxState.dry_run, null, b.getSummary());
            }
            try {
                JsonNode sent = MAPPER.readTree(intent.getPayloadJson()).get(0).get("lines").get(0);
                ObjectNode line = (ObjectNode) invoice.get("lines").get(0);
                line.set("qty_order", sent.get("qty_order"));
                for (String f : new String[] {"unit_price", "item_shortdescription"}) {
                    if (sent.has(f)) {
                        line.set(f, sent.get(f));
                    }
                }
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            Reconciler.After a = intent.getReconciler().after(null, null);
            return new HaloWriteResult(1, "u", a.isOk() ? OutboxState.verified : OutboxState.unknown, null, a.getDetail());
        }
    }

    private static PlannedLine preview(FakeQuantitySource src, FakeHalo halo, Map<Long, BigDecimal> lastQty) {
        RiSnapshot ri = RiSnapshot.parse(halo.invoice);
        LinePlanner.Input in = new LinePlanner.Input().now(Instant.parse("2027-01-01T02:00:00Z")).claims(Arrays.asList(new Claim(1, 100, -1, 5001, 910, 20)))
                .invoicesByClient(Collections.singletonMap(100L, Arrays.asList(ri))).lastWrittenByClaim(lastQty);
        DomainAttribution da = new DomainAttribution() {
            @Override
            public java.util.Optional<org.apache.cloudstack.halopsa.spi.Resolution> resolve(long domainId, Instant at) {
                return java.util.Optional.of(new org.apache.cloudstack.halopsa.spi.Resolution(new org.apache.cloudstack.halopsa.spi.MappingRow().setId(1).setHaloClientId(100)
                        .setHaloClientName("Client 100").setServiceClass(ServiceClass.CUSTOMER).setBillable(true)));
            }

            @Override
            public java.util.Set<Long> domainsOf(long client, Instant at) {
                return Collections.singleton(7L);
            }
        };
        PreviewBuilder.Result r = PreviewBuilder.build(DEC, Arrays.asList(CORES), d -> Collections.<UsageRow>emptyList(), (row, day) -> java.util.Optional.empty(), null, in,
                Collections.<BillingMeterSource>singletonList(src), da);
        assertEquals(1, r.getLines().size());
        return r.getLines().get(0);
    }

    private static HaloWriteIntent intent(PlannedLine l, FakeHalo halo, String descField) {
        RiSnapshot.Line cur = RiSnapshot.parse(halo.invoice).line(5001);
        return ApplyRunner.quantityIntent(-1, 5001, "run-1", l.getProposedQty(), descField, null, cur, id -> halo.invoice, 1L);
    }

    @Test
    public void dryRunRecordsAQuantityOnlyWriteAndSendsAndFreezesNothing() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "16");
        FakeHalo halo = new FakeHalo(false, "8", "12.5");
        PlannedLine l = preview(src, halo, Collections.<Long, BigDecimal>emptyMap());
        assertEquals(Kind.QUANTITY, l.getKind());
        assertEquals(State.PLANNED, l.getState());
        HaloWriteResult r = halo.submit(intent(l, halo, "item_shortdescription"));
        assertEquals(OutboxState.dry_run, r.getState());
        JsonNode sent = MAPPER.readTree(halo.payloads.get(0)).get(0).get("lines").get(0);
        assertEquals(16, sent.get("qty_order").asInt());
        assertFalse(sent.has("unit_price"));
        assertFalse(sent.has("item_shortdescription"));
        assertEquals(8, halo.invoice.get("lines").get(0).get("qty_order").asInt());
        ExternalGroup g = new ExternalGroup(100, "licensing", l.getSnapshotKey());
        g.domainIds.addAll(l.getDomainIds());
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        assertTrue(ApplyRunner.callApplied(Collections.singletonList(g), Mode.DRYRUN, reg, "run-1").isEmpty());
        assertFalse(src.calls.toString(), src.calls.toString().contains("applied"));
    }

    @Test
    public void liveApplyWritesOnlyTheQuantityReadsBackAndFreezesTheSnapshot() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "16");
        FakeHalo halo = new FakeHalo(true, "8", "12.5");
        PlannedLine l = preview(src, halo, Collections.<Long, BigDecimal>emptyMap());
        HaloWriteResult r = halo.submit(intent(l, halo, "item_shortdescription"));
        assertEquals(r.getMessage(), OutboxState.verified, r.getState());
        JsonNode line = halo.invoice.get("lines").get(0);
        assertEquals(16, line.get("qty_order").asInt());
        assertEquals(0, new BigDecimal("12.5").compareTo(line.get("unit_price").decimalValue()));
        assertEquals("hand written", line.get("item_shortdescription").asText());
        ExternalGroup g = new ExternalGroup(100, "licensing", l.getSnapshotKey());
        g.domainIds.addAll(l.getDomainIds());
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        assertTrue(ApplyRunner.callApplied(Collections.singletonList(g), Mode.LIVE, reg, "run-1").isEmpty());
        assertEquals(Arrays.asList("read:halo:2026-12", "ready:halo:2026-12:7", "applied:snap-halo:2026-12:run-1"), src.calls);
        assertEquals(Collections.singleton(7L), src.appliedDomains.get(0));
        // the next preview sees what was written: no change
        assertEquals(State.NO_CHANGE, preview(src, halo, Collections.singletonMap(1L, new BigDecimal("16"))).getState());
    }

    @Test
    public void aQuantityHaloDidNotTakeFailsTheReadBack() throws Exception {
        FakeQuantitySource src = new FakeQuantitySource().qrow(7, "spla.windows.core", "16");
        FakeHalo halo = new FakeHalo(true, "8", "12.5");
        PlannedLine l = preview(src, halo, Collections.<Long, BigDecimal>emptyMap());
        HaloWriteIntent in = intent(l, halo, null);
        // Halo answers with a different quantity than asked
        RiSnapshot.Line cur = RiSnapshot.parse(halo.invoice).line(5001);
        ObjectNode other = halo.invoice.deepCopy();
        ((ObjectNode) other.get("lines").get(0)).put("qty_order", 9);
        HaloWriteIntent stale = ApplyRunner.quantityIntent(-1, 5001, "run-1", l.getProposedQty(), null, null, cur, id -> other, 1L);
        Reconciler.After a = stale.getReconciler().after(null, null);
        assertFalse(a.isOk());
        assertTrue(a.getDetail(), a.getDetail().contains("read back 9, expected 16"));
        assertTrue(in.getPayloadJson().contains("qty_order"));
    }

    @Test
    public void liveWritesNeedTheSourceToAllowLive() {
        FakeQuantitySource src = new FakeQuantitySource();
        src.live = false;
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        ApplyRunner runner = new ApplyRunner(null, null, null, null, reg);
        assertNull(runner.liveRefusal("licensing", Mode.DRYRUN));
        assertTrue(runner.liveRefusal("licensing", Mode.LIVE).contains("liveAllowed"));
        src.live = true;
        assertNull(runner.liveRefusal("licensing", Mode.LIVE));
    }
}
