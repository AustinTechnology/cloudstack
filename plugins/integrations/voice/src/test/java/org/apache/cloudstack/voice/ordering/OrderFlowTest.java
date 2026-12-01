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
package org.apache.cloudstack.voice.ordering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.carrier.CarrierDid;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierOrderResult;
import org.apache.cloudstack.voice.carrier.CarrierOrdering;
import org.apache.cloudstack.voice.carrier.CarrierQuote;
import org.apache.cloudstack.voice.carrier.otw.OtwException;
import org.apache.cloudstack.voice.carrier.otw.OtwOrdering;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.junit.Before;
import org.junit.Test;

/** The order flow over fakes: what is sent to the carrier, how often, and what happens to the order when things go wrong. */
public class OrderFlowTest {
    private static final long DOMAIN = 7;

    static class MemRepo implements OrderRow.Repo {
        final Map<String, OrderRow> rows = new HashMap<>();
        long pending;

        @Override
        public void insert(OrderRow r) {
            r.id = rows.size() + 1;
            rows.put(r.uuid, r);
        }

        @Override
        public OrderRow find(String uuid) {
            return rows.get(uuid);
        }

        @Override
        public OrderRow findByJob(String jobUuid) {
            return rows.values().stream().filter(r -> jobUuid.equals(r.jobUuid)).findFirst().orElse(null);
        }

        @Override
        public boolean claim(String uuid, String jobUuid, String routingJson, String beforeNumbers) {
            OrderRow r = rows.get(uuid);
            if (r == null || !OrderRow.QUOTED.equals(r.state)) {
                return false;
            }
            r.state = OrderRow.SUBMITTED;
            r.jobUuid = jobUuid;
            r.routingJson = routingJson;
            r.beforeNumbers = beforeNumbers;
            return true;
        }

        @Override
        public void save(OrderRow r) {
            rows.put(r.uuid, r);
        }

        @Override
        public List<OrderRow> list(Long domainId, String state) {
            return new ArrayList<>(rows.values());
        }

        @Override
        public long pendingNumbers(long domainId) {
            return pending;
        }
    }

    static class TestClock extends Clock {
        final AtomicLong millis = new AtomicLong(Instant.parse("2026-12-01T00:00:00Z").toEpochMilli());

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }
    }

    MemRepo repo;
    WriteGuard guard;
    JobService jobs;
    HistoryService history;
    AssignmentService assignments;
    LimitService limits;
    VoiceNumberService numberService;
    CarrierOrdering ordering;
    CarrierNumbers numbers;
    TestClock clock;
    OrderFlow flow;
    OrderFlow.Carrier carrier;
    List<List<CarrierDid>> didLists;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        repo = new MemRepo();
        guard = mock(WriteGuard.class);
        when(guard.check(any(Area.class), anyList())).thenReturn(WriteGuard.Verdict.SEND);
        when(guard.mode(any(Area.class))).thenReturn(Mode.LIVE);
        jobs = mock(JobService.class);
        when(jobs.start(anyString(), anyString(), anyString(), any(Mode.class), anyString(), any())).thenReturn("job1");
        history = mock(HistoryService.class);
        assignments = mock(AssignmentService.class);
        // Mockito answers 0 for a Long return; the real service answers null for an unassigned subject
        when(assignments.resolve(any(SubjectType.class), anyString(), any(Instant.class))).thenReturn(null);
        limits = mock(LimitService.class);
        when(limits.checkedCreate(anyLong(), any(LimitType.class), anyLong(), any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
        numberService = mock(VoiceNumberService.class);
        ordering = mock(CarrierOrdering.class);
        numbers = mock(CarrierNumbers.class);
        clock = new TestClock();
        didLists = new ArrayList<>();
        didLists.add(Arrays.asList(did("61862884900", "Reception")));
        when(numbers.listDids()).thenAnswer(inv -> didLists.size() > 1 ? didLists.remove(0) : didLists.get(0));
        flow = new OrderFlow(repo, guard, jobs, history, assignments, limits, numberService, () -> 60, clock, ms -> clock.millis.addAndGet(ms));
        carrier = new OrderFlow.Carrier(1, ordering, numbers);
        when(ordering.quoteGeographic(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt())).thenAnswer(inv -> quote("geographic", "2.20", null, inv.getArgument(2)));
        when(ordering.quoteSpecial(anyString())).thenAnswer(inv -> quote(inv.getArgument(0), "11.00", "82.50", 1));
    }

    private static CarrierDid did(String number, String alias) {
        CarrierDid d = new CarrierDid();
        d.number = number;
        d.alias = alias;
        d.ipndLocationId = "101897";
        return d;
    }

    private static CarrierQuote quote(String kind, String price, String setup, int size) {
        CarrierQuote q = new CarrierQuote();
        q.kind = kind;
        q.pricePerMonth = price;
        q.setupFee = setup;
        q.rangeSize = size;
        q.confirmAction = "/voice/ordering/indial_confirm";
        return q;
    }

    private static List<Destination> routing() {
        Destination d = new Destination(Destination.Type.TRUNK, "76778");
        return Collections.singletonList(d);
    }

    private OrderRow quoteGeo(int size) {
        return flow.quote(carrier, "geographic", DOMAIN, "PERTH WA 6000", "101897", "Austin Subiaco", size, 5L);
    }

    private static String refusal(Runnable r) {
        try {
            r.run();
        } catch (ServerApiException e) {
            return e.getDescription();
        }
        fail("expected a refusal");
        return null;
    }

    // ---------------------------------------------------------------- quote

    @Test
    public void aQuoteIsARowAndChecksTheLimitIncludingPendingOrders() {
        repo.pending = 3;
        OrderRow o = quoteGeo(10);
        assertEquals(OrderRow.QUOTED, o.state);
        assertEquals("2.20", o.priceMonth);
        assertEquals(10, o.rangeSize);
        assertEquals(Instant.parse("2026-12-01T00:15:00Z"), o.quoteExpires);
        verify(limits).check(DOMAIN, LimitType.DIDS, 13);
        verify(ordering, never()).confirm(any());
    }

    @Test
    public void mobileIsNotOffered() {
        String m = refusal(() -> flow.quote(carrier, "mobile", DOMAIN, null, "101897", null, 1, 5L));
        assertTrue(m.contains("Mobile numbers are not offered"));
        verify(ordering, never()).quoteMobile(anyString());
    }

    @Test
    public void aSpecialQuoteIsOneNumberWhateverTheSize() {
        OrderRow o = flow.quote(carrier, "1300", DOMAIN, null, null, null, 100, 5L);
        assertEquals(1, o.rangeSize);
        assertEquals("82.50", o.setupFee);
        verify(limits).check(DOMAIN, LimitType.DIDS, 1);
    }

    @Test
    public void anEmergencyLocationOfAnotherCustomerIsRefused() {
        when(assignments.resolve(eq(SubjectType.IPND_LOCATION), eq("101897"), any(Instant.class))).thenReturn(99L);
        assertTrue(refusal(() -> quoteGeo(1)).contains("another customer"));
        verify(ordering, never()).quoteGeographic(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt());
    }

    // ---------------------------------------------------------------- order

    @Test
    public void aGoodOrderIsConfirmedOnceThenAssignedRoutedAndChecked() {
        OrderRow q = quoteGeo(1);
        CarrierOrderResult res = new CarrierOrderResult();
        res.numbers = "61862884915";
        when(ordering.confirm(any())).thenReturn(res);
        didLists.clear();
        didLists.add(Arrays.asList(did("61862884900", "Reception")));
        didLists.add(Arrays.asList(did("61862884900", "Reception"), did("61862884915", "api")));
        OrderRow o = flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        verify(ordering, times(1)).confirm(any());
        assertEquals(OrderRow.COMPLETED, o.state);
        assertEquals("61862884915", o.numbers);
        verify(assignments).assign(eq(SubjectType.DID), eq(1L), eq("61862884915"), eq(DOMAIN), eq(false), any(Instant.class), eq(5L));
        verify(assignments).assign(eq(SubjectType.IPND_LOCATION), eq(1L), eq("101897"), eq(DOMAIN), eq(false), any(Instant.class), eq(5L));
        verify(numberService).route(eq("61862884915"), anyList(), eq(5L));
        verify(jobs).finish(eq("job1"), eq(JobState.COMPLETED), anyString(), any());
        // the number is routed after it is assigned, and the confirm came before both
        org.mockito.InOrder in = org.mockito.Mockito.inOrder(ordering, assignments, numberService);
        in.verify(ordering).confirm(any());
        in.verify(assignments).assign(eq(SubjectType.DID), anyLong(), anyString(), anyLong(), anyBoolean(), any(), any());
        in.verify(numberService).route(anyString(), anyList(), any());
    }

    @Test
    public void theQuoteWorksOnceNotTwice() {
        OrderRow q = quoteGeo(1);
        CarrierOrderResult res = new CarrierOrderResult();
        res.numbers = "61862884915";
        when(ordering.confirm(any())).thenReturn(res);
        flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        assertTrue(refusal(() -> flow.order(carrier, q.uuid, "2.20", routing(), 5L)).contains("already used"));
        verify(ordering, times(1)).confirm(any());
    }

    @Test
    public void aStaleQuoteAndAWrongConfirmedPriceSendNothing() {
        OrderRow q = quoteGeo(1);
        assertTrue(refusal(() -> flow.order(carrier, q.uuid, "2.10", routing(), 5L)).contains("not the quoted price"));
        clock.millis.addAndGet(16 * 60 * 1000);
        assertTrue(refusal(() -> flow.order(carrier, q.uuid, "2.20", routing(), 5L)).contains("expired"));
        verify(ordering, never()).confirm(any());
        assertEquals(OrderRow.QUOTED, repo.find(q.uuid).state);
    }

    @Test
    public void withoutTheNumbersAreaNothingIsOrdered() {
        OrderRow q = quoteGeo(1);
        OrderFlow.Carrier bare = new OrderFlow.Carrier(1, ordering, null);
        assertTrue(refusal(() -> flow.order(bare, q.uuid, "2.20", routing(), 5L)).contains("numbers area"));
        verify(ordering, never()).confirm(any());
    }

    @Test
    public void aDryRunRecordsAndSendsNothing() {
        OrderRow q = quoteGeo(1);
        when(guard.check(any(Area.class), anyList())).thenReturn(WriteGuard.Verdict.RECORD_ONLY);
        OrderRow o = flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        assertEquals(OrderRow.QUOTED, o.state);
        verify(ordering, never()).confirm(any());
        verify(jobs).finish(eq("job1"), eq(JobState.COMPLETED), org.mockito.ArgumentMatchers.contains("dry run"), any());
    }

    @Test
    public void theGuardIsAskedAboutTheOrderKey() {
        OrderRow q = flow.quote(carrier, "1300", DOMAIN, null, null, null, 1, 5L);
        CarrierOrderResult res = new CarrierOrderResult();
        res.numbers = "611300285562";
        when(ordering.confirm(any())).thenReturn(res);
        flow.order(carrier, q.uuid, "11.00", routing(), 5L);
        verify(guard).check(Area.ORDERING, Collections.singletonList("order:1300"));
    }

    @Test
    public void aPriceThatMovedStopsTheOrderBeforeTheConfirm() {
        OrderRow q = quoteGeo(1);
        when(ordering.quoteGeographic(anyString(), anyString(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(quote("geographic", "2.42", null, 1));
        assertTrue(refusal(() -> flow.order(carrier, q.uuid, "2.20", routing(), 5L)).contains("price changed"));
        verify(ordering, never()).confirm(any());
        assertEquals(OrderRow.FAILED, repo.find(q.uuid).state);
    }

    @Test
    public void aRefusalByThePortalFailsTheOrder() {
        OrderRow q = quoteGeo(1);
        when(ordering.confirm(any())).thenThrow(new OtwException("Insufficient credit"));
        assertTrue(refusal(() -> flow.order(carrier, q.uuid, "2.20", routing(), 5L)).contains("Insufficient credit"));
        assertEquals(OrderRow.FAILED, repo.find(q.uuid).state);
        verify(ordering, times(1)).confirm(any());
        verify(numberService, never()).route(anyString(), anyList(), any());
    }

    @Test
    public void anUnknownOutcomeTimesOutAndFinishFindsTheNumberWithoutAnotherConfirm() {
        OrderRow q = quoteGeo(1);
        when(ordering.confirm(any())).thenThrow(new OtwOrdering.OutcomeUnknown("The order may have been sent: HTTP 500", null));
        OrderRow o = flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        assertEquals(OrderRow.TIMEDOUT, o.state);
        verify(jobs).finish(eq("job1"), eq(JobState.TIMED_OUT), anyString(), anyString());
        // later the number shows up on the account with OTW's default alias
        didLists.clear();
        didLists.add(Arrays.asList(did("61862884900", "Reception"), did("61862884915", "api")));
        OrderRow done = flow.finishOrder(carrier, q.uuid, null, 5L);
        assertEquals(OrderRow.COMPLETED, done.state);
        assertEquals("61862884915", done.numbers);
        verify(numberService).route(eq("61862884915"), anyList(), eq(5L));
        verify(ordering, times(1)).confirm(any());
    }

    @Test
    public void whenThePortalDoesNotNameTheNumbersTheDiffFindsThem() {
        OrderRow q = quoteGeo(1);
        CarrierOrderResult res = new CarrierOrderResult();
        when(ordering.confirm(any())).thenReturn(res);
        didLists.clear();
        didLists.add(Arrays.asList(did("61862884900", "Reception")));
        didLists.add(Arrays.asList(did("61862884900", "Reception")));
        didLists.add(Arrays.asList(did("61862884900", "Reception"), did("61862884915", "api")));
        OrderRow o = flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        assertEquals(OrderRow.COMPLETED, o.state);
        assertEquals("61862884915", o.numbers);
    }

    @Test
    public void noNewNumberWithinTheTimeoutLeavesATimedOutOrderNotAGuess() {
        OrderRow q = quoteGeo(1);
        when(ordering.confirm(any())).thenReturn(new CarrierOrderResult());
        OrderRow o = flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        assertEquals(OrderRow.TIMEDOUT, o.state);
        assertTrue(o.error.contains("not yet visible"));
        verify(assignments, never()).assign(any(), any(), anyString(), anyLong(), anyBoolean(), any(), any());
        verify(jobs).finish(eq("job1"), eq(JobState.TIMED_OUT), anyString(), any());
    }

    @Test
    public void severalNewNumbersForOneOrderAreAmbiguousAndNotClaimed() {
        OrderRow q = quoteGeo(1);
        when(ordering.confirm(any())).thenReturn(new CarrierOrderResult());
        didLists.clear();
        didLists.add(Arrays.asList(did("61862884900", "Reception")));
        didLists.add(Arrays.asList(did("61862884900", "Reception"), did("61862884915", "api"), did("61862884916", "api")));
        OrderRow o = flow.order(carrier, q.uuid, "2.20", routing(), 5L);
        assertEquals(OrderRow.TIMEDOUT, o.state);
        verify(assignments, never()).assign(any(), any(), anyString(), anyLong(), anyBoolean(), any(), any());
    }

    @Test
    public void withoutRoutingTheNumbersAreAssignedAndTheOrderStaysOpenForRouting() {
        OrderRow q = quoteGeo(1);
        CarrierOrderResult res = new CarrierOrderResult();
        res.numbers = "61862884915";
        when(ordering.confirm(any())).thenReturn(res);
        OrderRow o = flow.order(carrier, q.uuid, "2.20", null, 5L);
        assertEquals(OrderRow.SENT, o.state);
        verify(assignments).assign(eq(SubjectType.DID), eq(1L), eq("61862884915"), eq(DOMAIN), eq(false), any(Instant.class), eq(5L));
        verify(numberService, never()).route(anyString(), anyList(), any());
        // finish with a destination routes it, still without a second confirm
        OrderRow done = flow.finishOrder(carrier, q.uuid, routing(), 5L);
        assertEquals(OrderRow.COMPLETED, done.state);
        verify(numberService).route(eq("61862884915"), anyList(), eq(5L));
        verify(ordering, times(1)).confirm(any());
    }

    @Test
    public void aRoutingFailureAfterBillingKeepsTheNumbersAndSaysSo() {
        OrderRow q = quoteGeo(1);
        CarrierOrderResult res = new CarrierOrderResult();
        res.numbers = "61862884915";
        when(ordering.confirm(any())).thenReturn(res);
        org.mockito.Mockito.doThrow(new OtwException("DID not visible yet")).when(numberService).route(anyString(), anyList(), any());
        String m = refusal(() -> flow.order(carrier, q.uuid, "2.20", routing(), 5L));
        assertTrue(m.contains("routing failed"));
        OrderRow o = repo.find(q.uuid);
        assertEquals(OrderRow.SENT, o.state);
        assertEquals("61862884915", o.numbers);
        verify(jobs).finish(eq("job1"), eq(JobState.FAILED), any(), anyString());
    }

    @Test
    public void aNumberAlreadyOwnedByAnotherCustomerIsNotReassigned() {
        OrderRow q = quoteGeo(1);
        CarrierOrderResult res = new CarrierOrderResult();
        res.numbers = "61862884915";
        when(ordering.confirm(any())).thenReturn(res);
        when(assignments.resolve(eq(SubjectType.DID), eq("61862884915"), any(Instant.class))).thenReturn(99L);
        assertTrue(refusal(() -> flow.order(carrier, q.uuid, "2.20", routing(), 5L)).contains("already assigned to another customer"));
        verify(assignments, never()).assign(eq(SubjectType.DID), any(), anyString(), anyLong(), anyBoolean(), any(), any());
    }

    @Test
    public void finishRefusesAnOrderThatWasNeverSent() {
        OrderRow q = quoteGeo(1);
        assertTrue(refusal(() -> flow.finishOrder(carrier, q.uuid, routing(), 5L)).contains("Only an order that was sent"));
    }

    // ---------------------------------------------------------------- cancel

    @Test
    public void cancelNeedsTheNumberTypedAndGoesThroughTheGuard() {
        assertTrue(refusal(() -> flow.cancelNumber(carrier, "61862884915", "yes", 5L)).contains("Type the number"));
        verify(numbers, never()).cancelDid(anyString());
        when(assignments.resolve(eq(SubjectType.DID), eq("61862884915"), any(Instant.class))).thenReturn(DOMAIN);
        when(assignments.end(eq(SubjectType.DID), eq(1L), eq("61862884915"), any(Instant.class), eq(5L))).thenReturn(true);
        String r = flow.cancelNumber(carrier, "61862884915", "0862884915", 5L);
        assertEquals("cancelled 61862884915", r);
        verify(guard).check(Area.NUMBERS, Collections.singletonList("did:61862884915"));
        verify(numbers, times(1)).cancelDid("61862884915");
        verify(assignments).end(eq(SubjectType.DID), eq(1L), eq("61862884915"), any(Instant.class), eq(5L));
    }

    @Test
    public void aDryRunCancelAndAFailedCancelLeaveTheAssignmentAlone() {
        when(guard.check(any(Area.class), anyList())).thenReturn(WriteGuard.Verdict.RECORD_ONLY);
        assertTrue(flow.cancelNumber(carrier, "61862884915", "61862884915", 5L).startsWith("dry run"));
        verify(numbers, never()).cancelDid(anyString());
        when(guard.check(any(Area.class), anyList())).thenReturn(WriteGuard.Verdict.SEND);
        org.mockito.Mockito.doThrow(new OtwException.SessionExpired("session expired before submit; nothing sent")).when(numbers).cancelDid(anyString());
        assertTrue(refusal(() -> flow.cancelNumber(carrier, "61862884915", "61862884915", 5L)).contains("nothing was cancelled"));
        verify(assignments, never()).end(any(), any(), anyString(), any(), any());
    }
}
