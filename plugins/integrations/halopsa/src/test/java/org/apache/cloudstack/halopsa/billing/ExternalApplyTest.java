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
import static org.junit.Assert.assertNotNull;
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
import org.apache.cloudstack.halopsa.billing.engine.FakeMeterSource;
import org.apache.cloudstack.halopsa.billing.engine.LinePlanner;
import org.apache.cloudstack.halopsa.billing.engine.Period;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine;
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

/**
 * A fake source end to end without a database: preview with the real planner, then the apply path (write intent, Halo read-back, snapshot
 * callback) in dry-run and in live mode against an in-memory Halo recurring invoice.
 */
public class ExternalApplyTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Period DEC = Period.of("2026-12");
    private static final Sku CALLS = new Sku().setId(10).setUuid("s10").setName("calls").setSource(Sku.Source.EXTERNAL).setModel(Sku.Model.PRICED).setHaloItemId(900)
            .setMeterKey("voice.calls").setValidFrom(Instant.EPOCH);

    /** The Halo side: one recurring invoice line that a write changes only when the writer is live. */
    private static final class FakeHalo implements HaloWriter {
        final ObjectNode invoice;
        final boolean live;
        boolean ignorePrice;
        final List<String> payloads = new ArrayList<>();

        FakeHalo(boolean live, String qty, String price) throws Exception {
            this.live = live;
            this.invoice = (ObjectNode) MAPPER.readTree("{\"id\":-1,\"client_id\":100,\"disabled\":false,\"enddate\":\"2099-12-31T00:00:00\",\"nextcreationdate\":\"2027-01-31T16:00:00\","
                    + "\"most_recent_invoice_id\":0,\"lines\":[{\"id\":5001,\"_itemid\":900,\"qty_order\":" + qty + ",\"unit_price\":" + price
                    + ",\"item_quantity_decimal_places\":0,\"item_name\":\"Voice call charges\",\"item_shortdescription\":\"old\"}]}");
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
                if (!ignorePrice) {
                    line.set("unit_price", sent.get("unit_price"));
                }
                if (sent.has("item_shortdescription")) {
                    line.set("item_shortdescription", sent.get("item_shortdescription"));
                }
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            Reconciler.After a = intent.getReconciler().after(null, null);
            return new HaloWriteResult(1, "u", a.isOk() ? OutboxState.verified : OutboxState.unknown, null, a.getDetail());
        }
    }

    private static PlannedLine preview(FakeMeterSource src, FakeHalo halo, Map<Long, BigDecimal> lastQty, Map<Long, BigDecimal> lastPrice) {
        RiSnapshot ri = RiSnapshot.parse(halo.invoice);
        LinePlanner.Input in = new LinePlanner.Input().now(Instant.parse("2027-01-01T02:00:00Z")).claims(Arrays.asList(new Claim(1, 100, -1, 5001, 900, 10)))
                .invoicesByClient(Collections.singletonMap(100L, Arrays.asList(ri))).lastWrittenByClaim(lastQty).lastWrittenPriceByClaim(lastPrice);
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
        PreviewBuilder.Result r = PreviewBuilder.build(DEC, Arrays.asList(CALLS), d -> Collections.<UsageRow>emptyList(), (row, day) -> java.util.Optional.empty(), null, in,
                Collections.<BillingMeterSource>singletonList(src), da);
        assertEquals(1, r.getLines().size());
        return r.getLines().get(0);
    }

    private static HaloWriteIntent intent(PlannedLine l, FakeHalo halo, String descField) {
        RiSnapshot.Line cur = RiSnapshot.parse(halo.invoice).line(5001);
        return ApplyRunner.pricedIntent(-1, 5001, "run-1", l.getProposedQty(), l.getProposedPrice(), descField, l.getDescription(), cur, id -> halo.invoice, 1L);
    }

    @Test
    public void dryRunRecordsTheWriteWithPriceAndDescriptionAndSendsAndFreezesNothing() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.calls", "1", "123.45", "412 calls, 31:07:45");
        FakeHalo halo = new FakeHalo(false, "1", "0.0");
        PlannedLine l = preview(src, halo, Collections.<Long, BigDecimal>emptyMap(), Collections.<Long, BigDecimal>emptyMap());
        assertEquals(State.PLANNED, l.getState());
        HaloWriteResult r = halo.submit(intent(l, halo, "item_shortdescription"));
        assertEquals(OutboxState.dry_run, r.getState());
        JsonNode sent = MAPPER.readTree(halo.payloads.get(0)).get(0).get("lines").get(0);
        assertEquals(123.45, sent.get("unit_price").asDouble(), 0.0001);
        assertEquals(1, sent.get("qty_order").asInt());
        assertEquals("412 calls, 31:07:45", sent.get("item_shortdescription").asText());
        assertEquals(0, halo.invoice.get("lines").get(0).get("unit_price").decimalValue().compareTo(BigDecimal.ZERO));
        ExternalGroup g = new ExternalGroup(100, "voice", l.getSnapshotKey());
        g.domainIds.addAll(l.getDomainIds());
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        assertTrue(ApplyRunner.callApplied(Collections.singletonList(g), Mode.DRYRUN, reg, "run-1").isEmpty());
        assertFalse(src.calls.toString(), src.calls.toString().contains("applied"));
    }

    @Test
    public void liveApplyWritesReadsBackAndFreezesTheSnapshotForTheClientsDomains() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.calls", "1", "123.45", "412 calls, 31:07:45");
        FakeHalo halo = new FakeHalo(true, "1", "0.0");
        PlannedLine l = preview(src, halo, Collections.<Long, BigDecimal>emptyMap(), Collections.<Long, BigDecimal>emptyMap());
        HaloWriteResult r = halo.submit(intent(l, halo, "item_shortdescription"));
        assertEquals(r.getMessage(), OutboxState.verified, r.getState());
        assertEquals(0, new BigDecimal("123.45").compareTo(halo.invoice.get("lines").get(0).get("unit_price").decimalValue()));
        assertEquals("412 calls, 31:07:45", halo.invoice.get("lines").get(0).get("item_shortdescription").asText());
        ExternalGroup g = new ExternalGroup(100, "voice", l.getSnapshotKey());
        g.domainIds.addAll(l.getDomainIds());
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        assertTrue(ApplyRunner.callApplied(Collections.singletonList(g), Mode.LIVE, reg, "run-1").isEmpty());
        assertEquals(Arrays.asList("read:halo:2026-12", "ready:halo:2026-12:7", "applied:snap-halo:2026-12:run-1"), src.calls);
        assertEquals(Collections.singleton(7L), src.appliedDomains.get(0));
        // a line that did not verify is never frozen
        ExternalGroup bad = new ExternalGroup(100, "voice", "snap-x");
        bad.allVerified = false;
        src.calls.clear();
        ApplyRunner.callApplied(Collections.singletonList(bad), Mode.LIVE, reg, "run-1");
        assertTrue(src.calls.isEmpty());
        // the next preview sees what was written: no change
        assertEquals(State.NO_CHANGE, preview(src, halo, Collections.singletonMap(1L, BigDecimal.ONE), Collections.singletonMap(1L, new BigDecimal("123.45"))).getState());
    }

    @Test
    public void aPriceHaloDidNotTakeFailsTheReadBack() throws Exception {
        FakeMeterSource src = new FakeMeterSource().row(7, "voice.calls", "1", "123.45", "d");
        FakeHalo halo = new FakeHalo(true, "1", "0.0");
        halo.ignorePrice = true;
        PlannedLine l = preview(src, halo, Collections.<Long, BigDecimal>emptyMap(), Collections.<Long, BigDecimal>emptyMap());
        HaloWriteResult r = halo.submit(intent(l, halo, null));
        assertEquals(OutboxState.unknown, r.getState());
        assertTrue(r.getMessage(), r.getMessage().contains("read back unit price 0,"));
    }

    @Test
    public void aSourceThatRefusesToFreezeTurnsItsLinesIntoAConflict() throws Exception {
        FakeMeterSource src = new FakeMeterSource();
        src.applyFails = new IllegalStateException("snapshot superseded");
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        ExternalGroup g = new ExternalGroup(100, "voice", "snap-1");
        g.domainIds.add(7L);
        Map<ExternalGroup, String> failed = ApplyRunner.callApplied(Collections.singletonList(g), Mode.LIVE, reg, "run-1");
        assertTrue(failed.get(g), failed.get(g).contains("snapshot superseded") && failed.get(g).contains("new preview"));
        ExternalGroup orphan = new ExternalGroup(100, "gone", "snap-2");
        assertNotNull(ApplyRunner.callApplied(Collections.singletonList(orphan), Mode.LIVE, reg, "run-1").get(orphan));
    }

    @Test
    public void liveWritesNeedTheSourceToAllowLive() {
        FakeMeterSource src = new FakeMeterSource();
        src.live = false;
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(src);
        ApplyRunner runner = new ApplyRunner(null, null, null, null, reg);
        assertNull(runner.liveRefusal("voice", Mode.DRYRUN));
        assertTrue(runner.liveRefusal("voice", Mode.LIVE).contains("liveAllowed"));
        assertTrue(runner.liveRefusal("other", Mode.LIVE).contains("not registered"));
        src.live = true;
        assertNull(runner.liveRefusal("voice", Mode.LIVE));
    }

    @Test
    public void aSecondRegistrationOfTheSameKeyReplacesTheFirst() {
        BillingMeterRegistry reg = new BillingMeterRegistryImpl();
        reg.register(new FakeMeterSource());
        reg.register(new FakeMeterSource());
        assertEquals(1, reg.sources().size());
    }
}
