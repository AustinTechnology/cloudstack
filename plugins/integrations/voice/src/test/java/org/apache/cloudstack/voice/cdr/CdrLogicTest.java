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
package org.apache.cloudstack.voice.cdr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.carrier.CdrRow;
import org.junit.Test;

/** The pure rules of the CDR lane: time, masking, attribution, the Halo wording, readiness coverage, schedules and ingest planning. */
public class CdrLogicTest {
    private static final ZoneId AEST = ZoneId.of("Australia/Brisbane");

    private static CdrRow row(String callId, String time, String src, String dst, String dur, String state, String dir, String plan, String price, String sip, String divert) {
        CdrRow r = new CdrRow();
        r.callId = callId;
        r.dateTime = time;
        r.source = src;
        r.destination = dst;
        r.duration = dur;
        r.state = state;
        r.direction = dir;
        r.rateplan = plan;
        r.price = price;
        r.sipAuthUser = sip;
        r.divertReason = divert;
        return r;
    }

    // ---------------------------------------------------------------- time (DESIGN 6.2 item 4)

    @Test
    public void theThirtiethOfNovemberTestCallImportsAsUtc() {
        CdrRow call = row("test-call", "2026-11-30 02:39:27", "61400000000", "61862884915", "0", "UNANSWERED", "inbound", "", "0.00", "", "");
        CdrImporter.Parsed p = CdrImporter.parse(call, AEST);
        assertEquals(Instant.parse("2026-11-29T16:39:27Z"), p.start);
        assertEquals("00:39 AWST on the 30th is the usage day", LocalDate.of(2026, 11, 30), p.usageDay);
        assertEquals("UNANSWERED", p.state);
        assertEquals(0, p.duration);
        assertEquals("a fixed UTC+10, not Melbourne's daylight time", Instant.parse("2026-06-30T14:00:00Z"), CdrTime.startUtc("2026-07-01 00:00:00", AEST));
        assertEquals("halo:2026-12", CdrTime.monthKey(Instant.parse("2026-12-31T23:59:59Z")));
        assertEquals("112:05:45", CdrTime.hms(112 * 3600 + 5 * 60 + 45));
    }

    @Test
    public void costExIsTheGstInclusivePriceDividedByElevenTenths() {
        assertEquals(new BigDecimal("0.010000"), CdrImporter.costEx(new BigDecimal("0.011")));
        assertEquals(new BigDecimal("0.177273"), CdrImporter.costEx(new BigDecimal("0.195")));
        assertEquals(new BigDecimal("0.000000"), CdrImporter.costEx(BigDecimal.ZERO));
    }

    @Test
    public void unreadableRowsAreCountedAndRepeatedKeysKeptOnce() {
        List<CdrRow> rows = Arrays.asList(row("a", "2026-12-01 10:00:00", "1", "2", "5", "ANSWERED", "inbound", "", "0", "", ""),
                row("a", "2026-12-01 10:00:00", "1", "2", "5", "ANSWERED", "inbound", "", "0", "", ""),
                row("a", "2026-12-01 10:00:02", "1", "2", "5", "ANSWERED", "inbound", "", "0", "", ""),
                row("", "2026-12-01 10:00:00", "1", "2", "5", "ANSWERED", "inbound", "", "0", "", ""),
                row("b", "not a time", "1", "2", "5", "ANSWERED", "inbound", "", "0", "", ""));
        CdrImporter.Stats st = new CdrImporter.Stats();
        assertEquals("the same Call ID at another time is another row (retry legs)", 2, CdrImporter.parseBatch(rows, AEST, st).size());
        assertEquals(2, st.invalid);
    }

    // ---------------------------------------------------------------- masking (6.2 item 6)

    @Test
    public void theDivertingDidIsParsedBeforeTheHeaderIsMasked() {
        String h = "<sip:61882734550@192.168.150.14:5060;networkdivert=true>";
        assertEquals("61882734550", CdrMask.divertDid(h));
        assertEquals("<sip:6188xxxxxxx@x.x.x.x;networkdivert=true>", CdrMask.mask(h));
        assertEquals("a national number gets the country code", "61882734550", CdrMask.divertDid("<sip:0882734550@10.1.1.1>;reason=deflection"));
        assertNull(CdrMask.divertDid(""));
        assertNull(CdrMask.divertDid("<sip:anonymous@anonymous.invalid>"));
        assertNull(CdrMask.mask(""));
    }

    // ---------------------------------------------------------------- attribution (6.2 item 5)

    /** Trunks 58352 (domain 7, id 100) and 74629 (domain 8, id 101, caller ID 61892001111, shared); DIDs: 6188273# range for 9, 61862884915 for 7. */
    private static final class Fake implements CdrAttributor.Lookups {
        @Override
        public CdrAttributor.Owner trunkOwner(String sip, Instant at) {
            return "58352".equals(sip) ? new CdrAttributor.Owner(7, false) : "74629".equals(sip) ? new CdrAttributor.Owner(8, true) : null;
        }

        @Override
        public CdrAttributor.Owner didOwner(String n, Instant at) {
            return "61862884915".equals(n) ? new CdrAttributor.Owner(7, false) : n.startsWith("6188273") ? new CdrAttributor.Owner(9, false) : n.startsWith("611300") ? new CdrAttributor.Owner(7, false) : null;
        }

        @Override
        public Long trunkId(String sip) {
            return "58352".equals(sip) ? 100L : "74629".equals(sip) ? 101L : null;
        }

        @Override
        public List<String> sipUsersByCallerId(String cid) {
            return "61892001111".equals(cid) ? Collections.singletonList("74629") : "61892002222".equals(cid) ? Collections.singletonList("58352") : new ArrayList<String>();
        }

        @Override
        public Long didId(String n) {
            return 500L;
        }

        @Override
        public Long ratingTrunk(String n, Instant at) {
            return 100L;
        }
    }

    private static CdrAttributor.Result attribute(boolean outbound, String src, String dst, String sip, String divert) {
        return CdrAttributor.attribute(new Fake(), outbound, src, dst, sip, divert, Instant.parse("2026-12-02T01:00:00Z"));
    }

    @Test
    public void outboundIsAttributedBySipAuthUserFirst() {
        CdrAttributor.Result r = attribute(true, "61892002222", "61400111222", "58352", null);
        assertEquals("sipauth", r.how);
        assertEquals(Long.valueOf(7), r.domainId);
        assertEquals(Long.valueOf(100), r.trunkId);
    }

    @Test
    public void aPstnForwardLegWithoutSipAuthUserIsRatedAsOutboundForTheDivertingDid() {
        CdrAttributor.Result r = attribute(true, "61400999888", "61400111222", null, "61882734550");
        assertEquals("divert_did", r.how);
        assertEquals(Long.valueOf(9), r.domainId);
        assertEquals("the DID's rating trunk picks the offering", Long.valueOf(100), r.trunkId);
    }

    @Test
    public void aCallerIdMatchesATrunkUnlessTheTrunkIsShared() {
        CdrAttributor.Result own = attribute(true, "61892002222", "61400111222", null, null);
        assertEquals("cid", own.how);
        assertEquals(Long.valueOf(7), own.domainId);
        CdrAttributor.Result shared = attribute(true, "61892001111", "61400111222", null, null);
        assertEquals("a shared trunk's caller ID says nothing about the customer", "none", shared.how);
        CdrAttributor.Result sharedWithDid = attribute(true, "61862884915", "61400111222", "", null);
        assertEquals("source_did", sharedWithDid.how);
        assertEquals(Long.valueOf(7), sharedWithDid.domainId);
    }

    @Test
    public void inboundIsAttributedByTheDialledNumberAndNothingMatchedStaysUnattributed() {
        CdrAttributor.Result in = attribute(false, "61400999888", "611300123456", null, null);
        assertEquals("dest_did", in.how);
        assertEquals(Long.valueOf(7), in.domainId);
        CdrAttributor.Result testCall = attribute(false, "61400000000", "61862884915", "", "");
        assertEquals(Long.valueOf(7), testCall.domainId);
        CdrAttributor.Result none = attribute(true, "61400999888", "61400111222", null, null);
        assertEquals("none", none.how);
        assertFalse(none.attributed());
        assertEquals("an unassigned SIP user falls through to the caller ID and number", "none", attribute(true, "6199999999", "61400111222", "99999", null).how);
    }

    // ---------------------------------------------------------------- Halo lines (6.9)

    @Test
    public void callChargesAreOneAmountWithCountAndDuration() {
        assertEquals("412 calls, 31:07:45", BillingMath.callDescription(412, 31 * 3600 + 7 * 60 + 45, 0, 0));
        assertEquals("412 calls, 31:07:45; incl. 3 late calls (0:04:10) from earlier periods", BillingMath.callDescription(412, 31 * 3600 + 7 * 60 + 45, 3, 250));
        assertEquals("1 call, 0:00:07", BillingMath.callDescription(1, 7, 0, 0));
        assertEquals(new BigDecimal("12.35"), BillingMath.cents(new BigDecimal("12.345001")));
        assertEquals(new BigDecimal("12.34"), BillingMath.cents(new BigDecimal("12.344999")));
    }

    @Test
    public void didLinesAreOnePricePerTypeOrOneTotalAtMixedRates() {
        Map<BigDecimal, Integer> one = new LinkedHashMap<>();
        one.put(new BigDecimal("1.00"), 12);
        BillingMath.DidLine l = BillingMath.didLine("fnn", one);
        assertEquals(new BigDecimal("12"), l.quantity);
        assertEquals(new BigDecimal("1.00"), l.unitPriceEx);
        assertEquals("12 numbers", l.description);
        Map<BigDecimal, Integer> mixed = new LinkedHashMap<>();
        mixed.put(new BigDecimal("1.00"), 8);
        mixed.put(new BigDecimal("2.50"), 4);
        BillingMath.DidLine m = BillingMath.didLine("fnn", mixed);
        assertEquals(BigDecimal.ONE, m.quantity);
        assertEquals(new BigDecimal("18.00"), m.unitPriceEx);
        assertEquals("12 \u00d7 fnn at mixed rates", m.description);
        assertEquals("fnn_10", BillingMath.didType("geographic", 10));
        assertEquals("fnn_100", BillingMath.didType("other", 100));
        assertEquals("fnn", BillingMath.didType("geographic", 1));
        assertEquals("1300", BillingMath.didType("1300", 1));
    }

    @Test
    public void rateErrorsReadAsReasons() {
        assertEquals("4 calls without a category", CdrBilling.rateReason("uncategorised", 4));
        assertEquals("1 call without an offering", CdrBilling.rateReason("no_offering", 1));
        assertEquals("2 calls not rated yet", CdrBilling.rateReason(null, 2));
    }

    // ---------------------------------------------------------------- readiness coverage (6.7 rules 1 and 2)

    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2027-01-01T00:00:00Z");

    private static Map<LocalDate, Instant> fetchedAll(Instant at) {
        Map<LocalDate, Instant> m = new HashMap<>();
        for (LocalDate d = LocalDate.of(2026, 11, 30); !d.isAfter(LocalDate.of(2027, 1, 2)); d = d.plusDays(1)) {
            m.put(d, at);
        }
        return m;
    }

    @Test
    public void aPeriodIsCoveredOnlyByFetchesStartedAfterTheSettleTime() {
        Duration settle = Duration.ofMinutes(60);
        Instant uninvoiced = Instant.parse("2027-01-01T01:20:00Z");
        // the Jan 1 fetch at 01:20Z is 80 minutes after the period's end (and 11 h 20 after the 31st ended, 14:00Z): ready before the 02:00Z run
        assertTrue(BillingMath.coverageReasons(FROM, TO, AEST, settle, fetchedAll(Instant.parse("2027-01-01T01:20:00Z")), uninvoiced).isEmpty());
        // a fetch at 00:20Z on the 1st has not settled for the date that contains the period's end
        List<String> early = BillingMath.coverageReasons(FROM, TO, AEST, settle, fetchedAll(Instant.parse("2027-01-01T00:20:00Z")), uninvoiced);
        assertEquals(Collections.singletonList("CDR export not complete through 2027-01-01"), early);
        // a missing date in the middle is named
        Map<LocalDate, Instant> gap = fetchedAll(Instant.parse("2027-01-01T01:20:00Z"));
        gap.remove(LocalDate.of(2026, 12, 15));
        assertEquals(Collections.singletonList("CDR export not complete through 2026-12-15"), BillingMath.coverageReasons(FROM, TO, AEST, settle, gap, uninvoiced));
        // the uninvoiced snapshot must also be newer than the period's end plus the settle time
        List<String> late = BillingMath.coverageReasons(FROM, TO, AEST, settle, fetchedAll(Instant.parse("2027-01-01T01:20:00Z")), Instant.parse("2027-01-01T00:59:00Z"));
        assertEquals(1, late.size());
        assertTrue(late.get(0), late.get(0).startsWith("uninvoiced CDRs not fetched since 2027-01-01T01:00:00Z"));
        // the date before the period starts (it ended at 14:00Z on 30 Nov) is not needed
        Map<LocalDate, Instant> noNov = fetchedAll(Instant.parse("2027-01-01T01:20:00Z"));
        noNov.remove(LocalDate.of(2026, 11, 30));
        assertTrue(BillingMath.coverageReasons(FROM, TO, AEST, settle, noNov, uninvoiced).isEmpty());
    }

    // ---------------------------------------------------------------- reconcile schedule (6.6 item 1)

    @Test
    public void theStatementIsReadHourlyFromThe28thUntilTheInvoiceIsSeenThenDaily() {
        Instant d28 = Instant.parse("2026-12-27T14:30:00Z"); // 00:30 AEST on the 28th
        assertEquals(LocalDate.of(2026, 11, 28), CdrReconciler.cycleStart(LocalDate.of(2026, 12, 15)));
        assertEquals(LocalDate.of(2026, 12, 28), CdrReconciler.cycleStart(LocalDate.of(2026, 12, 29)));
        assertTrue(CdrReconciler.due(d28, d28.minusSeconds(3600), false, AEST));
        assertFalse(CdrReconciler.due(d28, d28.minusSeconds(3600), true, AEST));
        assertTrue(CdrReconciler.due(d28, d28.minus(Duration.ofHours(25)), true, AEST));
        Instant mid = Instant.parse("2026-12-10T03:00:00Z");
        assertFalse(CdrReconciler.due(mid, mid.minusSeconds(7200), false, AEST));
        assertTrue(CdrReconciler.due(mid, null, false, AEST));
    }

    @Test
    public void noInvoiceFortyEightHoursAfterTheTwentyEighthRaisesTheAlert() {
        assertFalse(CdrReconciler.invoiceOverdue(Instant.parse("2026-12-29T13:00:00Z"), false, 48, AEST));
        assertTrue(CdrReconciler.invoiceOverdue(Instant.parse("2026-12-29T15:00:00Z"), false, 48, AEST));
        assertFalse("seen", CdrReconciler.invoiceOverdue(Instant.parse("2026-12-29T15:00:00Z"), true, 48, AEST));
        assertFalse("not yet the 28th", CdrReconciler.invoiceOverdue(Instant.parse("2026-12-20T15:00:00Z"), false, 48, AEST));
    }

    @Test
    public void totalsAgreeWithinADollarAndMoneyParses() {
        assertTrue(CdrReconciler.withinTolerance(new BigDecimal("434.43"), new BigDecimal("434.32")));
        assertFalse(CdrReconciler.withinTolerance(new BigDecimal("434.43"), new BigDecimal("430.00")));
        assertFalse(CdrReconciler.withinTolerance(null, new BigDecimal("1")));
        assertEquals(new BigDecimal("1234.50"), CdrReconciler.money("$1,234.50"));
        assertNull(CdrReconciler.money(""));
        assertNull(CdrReconciler.money("n/a"));
    }

    private static Map<String, String> statementRow(String date, String type, String reference) {
        Map<String, String> m = new HashMap<>();
        m.put("date", date);
        m.put("type", type);
        m.put("reference", reference);
        return m;
    }

    @Test
    public void theHistoryTakesUnknownInvoicesBeforeTheReconcileWindowOldestFirst() {
        List<Map<String, String>> statement = Arrays.asList(statementRow("2026-11-28", "invoice", "860064"), statementRow("2026-10-28", "invoice", "853946"),
                statementRow("2026-09-28", "invoice", "847876"), statementRow("2026-09-28", "payment", "P1"), statementRow("2026-08-28", "invoice", "841724"),
                statementRow("2023-04-28", "invoice", "564222"), statementRow("2026-07-28", "invoice", ""));
        // voice.billing.start 2026-12-01 less 35 days: the regular reconcile owns 28 Oct onwards
        List<String[]> todo = CdrReconciler.historyInvoices(statement, LocalDate.of(2026, 10, 27), new HashSet<>(Collections.singletonList("847876")));
        assertEquals(2, todo.size());
        assertEquals("564222", todo.get(0)[1]);
        assertEquals("841724", todo.get(1)[1]);
        assertEquals("2026-08-28", todo.get(1)[0]);
    }

    @Test
    public void lateRowsInAPeriodWithAnAppliedRunAreCountedAsClosed() {
        List<Instant[]> windows = Collections.singletonList(new Instant[] {Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z")});
        List<Instant> starts = Arrays.asList(Instant.parse("2026-11-04T02:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-10-31T23:59:59Z"));
        assertEquals("the end of the window is exclusive and the start inclusive", 1, CdrReconciler.countClosed(starts, windows));
        assertEquals(0, CdrReconciler.countClosed(starts, new ArrayList<Instant[]>()));
    }

    // ---------------------------------------------------------------- ingest planning (6.2 items 1 and 2)

    @Test
    public void theExportBackFillsUncoveredDatesOfTheLast55DaysOtherwiseThreeDays() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        java.util.Set<LocalDate> covered = new java.util.HashSet<>();
        assertEquals("a first run back-fills 55 days", LocalDate.of(2026, 10, 7), CdrIngest.exportFrom(today, covered));
        for (LocalDate d = LocalDate.of(2026, 10, 7); !d.isAfter(today); d = d.plusDays(1)) {
            covered.add(d);
        }
        assertEquals("all covered: the last three days", LocalDate.of(2026, 11, 29), CdrIngest.exportFrom(today, covered));
        covered.remove(LocalDate.of(2026, 11, 20));
        assertEquals("catch up a missed date", LocalDate.of(2026, 11, 20), CdrIngest.exportFrom(today, covered));
        covered.add(LocalDate.of(2026, 11, 20));
        covered.removeIf(d -> d.isBefore(LocalDate.of(2026, 11, 29)));
        assertEquals("only the last three days covered (production before the fix)", LocalDate.of(2026, 10, 7), CdrIngest.exportFrom(today, covered));
    }

    @Test
    public void exportRangesStayWithinThirtyOneDays() {
        List<LocalDate[]> c = CdrIngest.chunks(LocalDate.of(2026, 10, 7), LocalDate.of(2026, 12, 1));
        assertEquals(2, c.size());
        assertEquals(LocalDate.of(2026, 11, 7), c.get(0)[1]);
        assertEquals(LocalDate.of(2026, 11, 8), c.get(1)[0]);
        assertEquals(LocalDate.of(2026, 12, 1), c.get(1)[1]);
        assertEquals(1, CdrIngest.chunks(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 1)).size());
    }

    @Test
    public void aKnownRowIsStampedRepricedOrFlaggedNeverDuplicated() {
        CdrRow same = row("a", "2026-12-01 10:00:00", "1", "2", "5", "ANSWERED", "outbound", "Mobile", "0.054", "58352", "");
        CdrRow dearer = row("b", "2026-12-01 10:05:00", "1", "2", "5", "ANSWERED", "outbound", "Mobile", "0.060", "58352", "");
        CdrRow billed = row("c", "2026-12-01 10:10:00", "1", "2", "5", "ANSWERED", "outbound", "Mobile", "0.070", "58352", "");
        CdrRow fresh = row("d", "2026-12-01 10:15:00", "1", "2", "5", "ANSWERED", "outbound", "Mobile", "0.070", "58352", "");
        for (CdrRow r : Arrays.asList(same, dearer, billed, fresh)) {
            r.invoiceNumber = "860064";
        }
        Map<String, CdrImporter.Known> held = new HashMap<>();
        held.put("a\u00012026-12-01 10:00:00", known(1, "0.054", false, null));
        held.put("b\u00012026-12-01 10:05:00", known(2, "0.054", false, "860064"));
        held.put("c\u00012026-12-01 10:10:00", known(3, "0.054", true, "860064"));
        CdrImporter.Stats st = new CdrImporter.Stats();
        CdrImporter.Plan plan = CdrImporter.plan(CdrImporter.parseBatch(Arrays.asList(same, dearer, billed, fresh), AEST, st), held, st);
        assertEquals(1, plan.fresh.size());
        assertEquals("d", plan.fresh.get(0).callId);
        assertEquals("the unbilled dearer row is re-priced and will be re-rated", 1, plan.repriced.size());
        assertEquals("the billed one is only flagged", 1, plan.flagged.size());
        assertEquals("only the row without an invoice number takes the stamp", 1, plan.invoiced.size());
        assertEquals(1, st.updated);
        assertEquals(1, st.priceChanged);
    }

    private static CdrImporter.Known known(long id, String price, boolean billed, String invoice) {
        CdrImporter.Known k = new CdrImporter.Known();
        k.id = id;
        k.priceInc = new BigDecimal(price);
        k.billed = billed;
        k.invoiceNumber = invoice;
        return k;
    }
}
