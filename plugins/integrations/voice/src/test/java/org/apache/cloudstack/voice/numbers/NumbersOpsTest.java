package org.apache.cloudstack.voice.numbers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.carrier.CarrierDialplan;
import org.apache.cloudstack.voice.carrier.CarrierDidDetail;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.carrier.otw.OtwException;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.numbers.NumbersOps.Result;
import org.apache.cloudstack.voice.numbers.NumbersStore.DialplanRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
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
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.junit.Before;
import org.junit.Test;
import org.mockito.invocation.Invocation;
import org.mockito.Mockito;

/**
 * The write template and the rules that sit around it, with the carrier, the guard, the jobs and History mocked (no database): dry run sends
 * nothing, the allowlist refuses before a job exists, a vendor failure ends the job Failed, a password never reaches a job or History, and the
 * routing rules (ownership, IPND warning, the dialplan replace record) hold before and after the carrier call.
 */
public class NumbersOpsTest {
    private static final long CUSTOMER = 7;
    private static final String PW = "NEW-pw-Secret-9";

    private NumbersOps ops;
    private NumbersRouting routing;
    private WriteGuard guard;
    private JobService jobs;
    private HistoryService history;
    private AssignmentService assignments;
    private LimitService limits;
    private NumbersStore store;
    private CarrierNumbers carrier;

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    @Before
    public void wire() throws Exception {
        ops = new NumbersOps();
        routing = new NumbersRouting();
        guard = mock(WriteGuard.class);
        jobs = mock(JobService.class);
        history = mock(HistoryService.class);
        assignments = mock(AssignmentService.class);
        limits = mock(LimitService.class);
        store = mock(NumbersStore.class);
        carrier = mock(CarrierNumbers.class);
        ProviderStore providers = mock(ProviderStore.class);
        VoiceCarrierDriver driver = mock(VoiceCarrierDriver.class);
        VoiceProvider provider = new VoiceProvider();
        provider.id = 1;
        provider.type = "otw";
        when(providers.load(1L)).thenReturn(provider);
        when(driver.type()).thenReturn("otw");
        when(driver.numbers(provider)).thenReturn(carrier);
        when(jobs.start(anyString(), anyString(), anyString(), any(Mode.class), anyString(), any())).thenReturn("job-1");
        when(guard.check(any(Area.class), any())).thenReturn(WriteGuard.Verdict.SEND);
        when(assignments.resolve(any(SubjectType.class), anyString(), any(Instant.class))).thenReturn(CUSTOMER);
        set(ops, "providers", providers);
        set(ops, "guard", guard);
        set(ops, "jobs", jobs);
        set(ops, "history", history);
        set(ops, "assignments", assignments);
        set(ops, "limits", limits);
        set(ops, "store", store);
        set(ops, "drivers", Arrays.asList(driver));
        set(routing, "ops", ops);
        set(routing, "store", store);
        set(routing, "assignments", assignments);
        set(routing, "jobs", jobs);
        set(routing, "history", history);
    }

    private static TrunkRow trunk() {
        TrunkRow t = new TrunkRow();
        t.id = 11;
        t.uuid = "trunk-uuid";
        t.providerId = 1;
        t.type = "sip";
        t.carrierId = "75778";
        t.sipUser = "76778";
        t.alias = "Old alias";
        t.channelLimit = 2;
        return t;
    }

    private static DidRow did() {
        DidRow d = new DidRow();
        d.id = 21;
        d.uuid = "did-uuid";
        d.providerId = 1;
        d.number = "61862884915";
        d.firstDestination = "SIP/76778@sip.netsip.net.au";
        d.destinationsJson = NumbersJson.toJson(Collections.singletonList(new Destination(Destination.Type.TRUNK, "76778")));
        return d;
    }

    private static CarrierTrunk carrierTrunk(String alias) {
        CarrierTrunk c = new CarrierTrunk();
        c.carrierId = "75778";
        c.sipUser = "76778";
        c.alias = alias;
        c.channelLimit = 2;
        return c;
    }

    /** Every string any mocked recorder was given: a secret must not be in any of them. */
    private String everythingRecorded() {
        StringBuilder b = new StringBuilder();
        for (Object m : new Object[] {jobs, history, store}) {
            for (Invocation i : Mockito.mockingDetails(m).getInvocations()) {
                b.append(Arrays.toString(i.getArguments())).append('\n');
            }
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- the write template

    @Test
    public void aLiveUpdateSendsOnceRereadsRecordsTheDiffAndFinishesTheJob() {
        when(carrier.listTrunks()).thenReturn(Arrays.asList(carrierTrunk("New alias")));
        when(store.trunkById(11)).thenReturn(trunk());
        TrunkChange c = new TrunkChange();
        c.alias = "New alias";
        Result<TrunkRow> r = ops.updateTrunk(trunk(), c, 5L);
        assertFalse(r.dryRun);
        verify(guard).check(Area.NUMBERS, Collections.singletonList("trunk:76778"));
        verify(carrier).editTrunk("76778", c);
        verify(carrier).listTrunks();
        verify(store).updateTrunk(eq(11L), eq("New alias"), any(), any(), any(), any(), any(), any(), any());
        verify(history).record(eq("trunk"), eq("trunk-uuid"), eq("VOICE.TRUNK.UPDATE"), org.mockito.ArgumentMatchers.contains("alias: 'Old alias' -> 'New alias'"), eq(5L));
        verify(jobs).finish("job-1", JobState.COMPLETED, "ok", null);
    }

    @Test
    public void aDryRunRecordsTheRequestAndNeverTouchesTheCarrier() {
        when(guard.check(any(Area.class), any())).thenReturn(WriteGuard.Verdict.RECORD_ONLY);
        TrunkChange c = new TrunkChange();
        c.alias = "New alias";
        Result<TrunkRow> r = ops.updateTrunk(trunk(), c, 5L);
        assertTrue(r.dryRun);
        assertTrue(r.message.contains("nothing was sent"));
        Mockito.verifyNoInteractions(carrier);
        verify(jobs).start(eq("trunk"), eq("trunk-uuid"), eq("trunk.update"), eq(Mode.DRYRUN), anyString(), eq(5L));
        verify(jobs).finish("job-1", JobState.COMPLETED, "dry run: nothing sent", null);
        verify(store, never()).updateTrunk(anyLong(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    public void theAllowlistRefusesBeforeAnyJobOrCarrierCall() {
        when(guard.check(any(Area.class), any())).thenThrow(new ServerApiException(org.apache.cloudstack.api.ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "76778 is not on voice.write.allowlist"));
        try {
            ops.rotate(trunk(), 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("allowlist"));
        }
        Mockito.verifyNoInteractions(carrier);
        Mockito.verifyNoInteractions(jobs);
    }

    @Test
    public void aVendorFailureEndsTheJobFailedAndReachesTheCallerAsARefusal() {
        org.mockito.Mockito.doThrow(new OtwException("The portal said: invalid subnet")).when(carrier).editTrunk(anyString(), any(TrunkChange.class));
        TrunkChange c = new TrunkChange();
        c.alias = "x";
        try {
            ops.updateTrunk(trunk(), c, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("invalid subnet"));
        }
        verify(jobs).finish("job-1", JobState.FAILED, null, "The portal said: invalid subnet");
        verify(store, never()).updateTrunk(anyLong(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    public void malformedInputIsRefusedBeforeTheGuardOrTheCarrier() {
        TrunkChange c = new TrunkChange();
        c.subnets = Arrays.asList("999.1.1.1");
        try {
            ops.updateTrunk(trunk(), c, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("not an IPv4"));
        }
        Mockito.verifyNoInteractions(guard);
        Mockito.verifyNoInteractions(carrier);
    }

    @Test
    public void aChannelIncreaseOverTheLimitIsRefusedBeforeAnythingIsSent() {
        org.mockito.Mockito.doThrow(new ServerApiException(org.apache.cloudstack.api.ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "channels limit reached"))
                .when(limits).check(CUSTOMER, LimitType.CHANNELS, 4);
        TrunkChange c = new TrunkChange();
        c.channelLimit = 6;
        try {
            ops.updateTrunk(trunk(), c, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("limit"));
        }
        Mockito.verifyNoInteractions(carrier);
        // lowering or keeping the number is never limit-checked
        c.channelLimit = 1;
        when(carrier.listTrunks()).thenReturn(Arrays.asList(carrierTrunk("a")));
        when(store.trunkById(11)).thenReturn(trunk());
        ops.updateTrunk(trunk(), c, 5L);
        verify(limits, Mockito.times(1)).check(anyLong(), eq(LimitType.CHANNELS), anyLong());
    }

    // ---------------------------------------------------------------- secrets

    @Test
    public void aRotatedPasswordIsReturnedInMemoryAndReachesNoJobHistoryOrRow() {
        when(carrier.rotateTrunkPassword("76778")).thenReturn(PW);
        Result<String> r = ops.rotate(trunk(), 5L);
        assertEquals(PW, r.value);
        String recorded = everythingRecorded();
        assertFalse("jobs, History and the store never see the password", recorded.contains(PW));
        verify(history).record(eq("trunk"), eq("trunk-uuid"), eq("VOICE.TRUNK.ROTATE"), eq("SIP password rotated"), eq(5L));
    }

    @Test
    public void aRevealIsALiveReadThatWritesNothingAndIsNeverRetriedFromACache() {
        when(carrier.readTrunkPassword("76778")).thenReturn(PW);
        assertEquals(PW, ops.fetchPassword(trunk()));
        assertEquals(PW, ops.fetchPassword(trunk()));
        verify(carrier, Mockito.times(2)).readTrunkPassword("76778");
        Mockito.verifyNoInteractions(jobs);
        Mockito.verifyNoInteractions(store);
        assertFalse(everythingRecorded().contains(PW));
        TrunkRow teams = trunk();
        teams.type = "teams_dr";
        try {
            ops.fetchPassword(teams);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("no SIP password"));
        }
    }

    // ---------------------------------------------------------------- routing

    private static CarrierDidDetail detail(String ipnd, Destination... d) {
        CarrierDidDetail x = new CarrierDidDetail();
        x.number = "61862884915";
        x.ipndLocation = ipnd;
        x.destinations = new ArrayList<>(Arrays.asList(d));
        return x;
    }

    @Test
    public void routingARecordsBeforeAndAfterAndSaysSoWhenTheEmergencyLocationMoved() {
        Destination to = new Destination(Destination.Type.TRUNK, "76778");
        when(carrier.getDid("61862884915")).thenReturn(detail("1234", new Destination(Destination.Type.PSTN, "61412345678")), detail("9999", to));
        when(store.didByUuid("did-uuid")).thenReturn(did());
        DestinationRules.Context ctx = new DestinationRules.Context();
        ctx.admin = true;
        Result<DidRow> r = routing.route(did(), Arrays.asList(to), ctx, 5L);
        assertFalse(r.dryRun);
        verify(carrier).routeDid("61862884915", Arrays.asList(to), null, null);
        verify(history).record(eq("number"), eq("did-uuid"), eq("VOICE.NUMBER.ROUTE"), eq("Routing changed. Before: pstn:61412345678. After: trunk:76778"), eq(5L));
        verify(history).record(eq("number"), eq("did-uuid"), eq("VOICE.NUMBER.IPND.CHANGED"), org.mockito.ArgumentMatchers.contains("1234"), eq(5L));
        verify(store).saveDestinations(eq(21L), anyString(), eq("SIP/76778@sip.netsip.net.au"));
    }

    @Test
    public void aCustomerCannotRouteToAnotherDomainsTrunkAndNothingIsSent() {
        DestinationRules.Context ctx = new DestinationRules.Context();
        ctx.admin = false;
        ctx.ownTrunk = t -> false;
        try {
            routing.route(did(), Arrays.asList(new Destination(Destination.Type.TRUNK, "80001")), ctx, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("does not belong to this domain"));
        }
        Mockito.verifyNoInteractions(carrier);
        Mockito.verifyNoInteractions(jobs);
    }

    @Test
    public void assigningNumbersToADialplanRecordsTheRoutingItReplacesAndRefusesAnotherDomainsNumber() {
        DialplanRow plan = new DialplanRow();
        plan.id = 31;
        plan.uuid = "plan-uuid";
        plan.providerId = 1;
        plan.carrierId = "6002";
        plan.name = "TEST";
        when(store.didByNumber("61862884915")).thenReturn(did());
        when(assignments.resolve(eq(SubjectType.DIALPLAN), eq("6002"), any(Instant.class))).thenReturn(CUSTOMER);
        when(assignments.resolve(eq(SubjectType.DID), eq("61862884915"), any(Instant.class))).thenReturn(CUSTOMER);
        when(carrier.assignDialplan(6002L, Arrays.asList("61862884915"))).thenReturn(new CarrierDialplan());
        Result<List<String>> r = routing.assignNumbers(plan, Arrays.asList("+61 862884915"), false, 5L);
        assertEquals(Arrays.asList("61862884915"), r.value);
        verify(history).record(eq("number"), eq("did-uuid"), eq("VOICE.DIALPLAN.ASSIGN"), org.mockito.ArgumentMatchers.contains("Replaced routing: trunk:76778"), eq(5L));
        verify(guard).check(Area.NUMBERS, Arrays.asList("dialplan:6002", "did:61862884915"));
        verify(store).saveDestinations(eq(21L), anyString(), eq("DIALPLAN/6002"));
        verify(store).setDidTrunk(21L, null);

        when(assignments.resolve(eq(SubjectType.DID), eq("61862884915"), any(Instant.class))).thenReturn(99L);
        try {
            routing.assignNumbers(plan, Arrays.asList("61862884915"), false, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("does not belong to the dialplan's domain"));
        }
        verify(carrier, Mockito.times(1)).assignDialplan(anyLong(), any());
    }

    @Test
    public void aDialplanWithTargetsTheEditorCannotWriteIsNotRewrittenThroughIt() {
        DialplanRow plan = new DialplanRow();
        plan.id = 31;
        plan.uuid = "plan-uuid";
        plan.providerId = 1;
        plan.carrierId = "6002";
        plan.name = "TEST";
        org.apache.cloudstack.voice.carrier.otw.OtwNumbers.Dialplan cur = new org.apache.cloudstack.voice.carrier.otw.OtwNumbers.Dialplan();
        cur.carrierId = 6002;
        cur.rawTargets = Arrays.asList("RINGALL/76778-76779");
        when(carrier.getDialplan(6002L)).thenReturn(cur);
        DestinationRules.Context ctx = new DestinationRules.Context();
        ctx.admin = true;
        try {
            routing.updateDialplan(plan, null, null, Arrays.asList(new Destination(Destination.Type.TRUNK, "76778")), ctx, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("RINGALL"));
        }
        verify(carrier, never()).editDialplan(anyLong(), any(), any(), any());
        // name and active state alone are still allowed
        when(carrier.editDialplan(eq(6002L), eq("Renamed"), any(), eq(null))).thenReturn(cur);
        routing.updateDialplan(plan, "Renamed", null, null, ctx, 5L);
        verify(carrier).editDialplan(eq(6002L), eq("Renamed"), any(), eq(null));
    }

    @Test
    public void deletingADialplanThatNumbersStillUseIsRefused() {
        DialplanRow plan = new DialplanRow();
        plan.id = 31;
        plan.uuid = "plan-uuid";
        plan.providerId = 1;
        plan.carrierId = "6002";
        plan.name = "TEST";
        when(store.didsWithFirstDestination("DIALPLAN/6002")).thenReturn(Arrays.asList(did()));
        try {
            routing.deleteDialplan(plan, 5L);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getDescription().contains("61862884915"));
        }
        Mockito.verifyNoInteractions(carrier);
        verify(guard, never()).check(any(Area.class), any());
        verify(store, never()).removeDialplan(anyLong());
    }
}
