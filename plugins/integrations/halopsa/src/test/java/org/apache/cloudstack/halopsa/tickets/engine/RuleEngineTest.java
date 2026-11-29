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
package org.apache.cloudstack.halopsa.tickets.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.halopsa.tickets.engine.Ports.CreateResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.ResolveResult;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Outcome;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.junit.Before;
import org.junit.Test;

/** Dedupe, update-not-duplicate, auto-resolve, first-evaluation (start-up) suppression, maintenance, flood control and dry-run (DESIGN section 8). */
public class RuleEngineTest {
    private FakeWorld w;
    private RuleEngine e;
    private Rule host;
    private List<Rule> rules;

    @Before
    public void setUp() {
        w = new FakeWorld();
        e = w.engine();
        host = new Rule().setId(1).setUuid("aaaaaaaa-0000").setName("host").setSource("alert")
                .setMatchJson("{\"names\":[\"ALERT.COMPUTE.HOST\"],\"key_regex\":\"name: (\\\\S+)\"}").setRecoveryJson("{\"subject_regex\":\"(?i)host is up\"}").compile();
        rules = Collections.singletonList(host);
        e.beginTick();
    }

    private Signal host(String id, String subject, Instant at) {
        return new Signal("alert", id, "ALERT.COMPUTE.HOST", subject, subject, at);
    }

    @Test
    public void aFaultRaisesOneTicketAndRecordsALink() {
        assertEquals(Outcome.ticketed, e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertEquals(1, w.created.size());
        assertEquals(1, w.links.size());
        Link l = w.links.get(0);
        assertEquals("cs:aaaaaaaa:p1-hv01", l.getDedupeKey());
        assertNotNull(l.getHaloTicketId());
        assertEquals(12L, l.getHaloClientId());
        assertEquals(1, w.count(Outcome.ticketed));
    }

    @Test
    public void aRepeatUpdatesTheOpenTicketInsteadOfRaisingAnother() {
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        w.now = w.now.plusSeconds(60);
        e.beginTick();
        assertEquals(Outcome.correlated, e.handle(rules, host("2", "Host down, name: p1-hv01 (id:x)", w.now)));
        w.now = w.now.plusSeconds(60);
        assertEquals(Outcome.correlated, e.handle(rules, host("3", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertEquals(1, w.created.size());
        assertEquals(3, w.links.get(0).getOccurrenceCount());
        // one private note per re-occurrence interval, not one per signal
        assertEquals(1, w.notes.size());
        w.now = w.now.plusSeconds(3601);
        e.handle(rules, host("4", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        assertEquals(2, w.notes.size());
    }

    @Test
    public void aDifferentEntityIsAnotherTicket() {
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        e.handle(rules, host("2", "Host disconnected, name: p1-hv02 (id:y)", w.now));
        assertEquals(2, w.created.size());
    }

    @Test
    public void afterTheCorrelationWindowANewTicketIsRaisedAndTheOldLinkExpires() {
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        w.now = w.now.plusSeconds(86400 + 60);
        w.startupCutoff = w.now.minusSeconds(600);
        e.beginTick();
        assertEquals(Outcome.ticketed, e.handle(rules, host("2", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertEquals(2, w.created.size());
        assertEquals(Link.EXPIRED, w.links.get(0).getState());
        assertEquals(Link.OPEN, w.links.get(1).getState());
    }

    @Test
    public void aRecoverySignalResolvesTheTicket() {
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        w.now = w.now.plusSeconds(300);
        assertEquals(Outcome.resolved, e.handle(rules, host("2", "Host is up, name: p1-hv01", w.now)));
        assertEquals(1, w.resolved.size());
        assertEquals(Link.RESOLVED_BY_PLUGIN, w.links.get(0).getState());
        assertNotNull(w.links.get(0).getResolved());
        // the next fault of the same host is a new ticket
        assertEquals(Outcome.ticketed, e.handle(rules, host("3", "Host disconnected, name: p1-hv01 (id:x)", w.now.plusSeconds(60))));
        assertEquals(2, w.created.size());
    }

    @Test
    public void aTicketSomebodyWorkedStaysOpenAndOnlyGetsANote() {
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        w.resolveResult = ResolveResult.LEFT_OPEN_NOTED;
        e.handle(rules, host("2", "Host is up, name: p1-hv01", w.now.plusSeconds(300)));
        Link l = w.links.get(0);
        assertEquals(Link.OPEN, l.getState());
        assertNotNull(l.getResolved());
        // and a later fault of the same host folds into that same ticket again and clears the recovered mark
        assertEquals(Outcome.correlated, e.handle(rules, host("3", "Host disconnected, name: p1-hv01 (id:x)", w.now.plusSeconds(400))));
        assertNull(l.getResolved());
        assertEquals(1, w.created.size());
    }

    @Test
    public void aTicketAlreadyClosedInHaloIsMarkedSo() {
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        w.resolveResult = ResolveResult.CLOSED_IN_HALO;
        e.handle(rules, host("2", "Host is up, name: p1-hv01", w.now.plusSeconds(300)));
        assertEquals(Link.CLOSED_IN_HALO, w.links.get(0).getState());
    }

    @Test
    public void aRecoveryWithoutAnOpenTicketDoesNothing() {
        assertEquals(Outcome.unmatched, e.handle(rules, host("1", "Host is up, name: p9-hv09", w.now)));
        assertTrue(w.created.isEmpty());
        assertTrue(w.resolved.isEmpty());
    }

    @Test
    public void aRuleThatDoesNotAutoResolveOnlyNotes() {
        Rule storage = new Rule().setId(2).setUuid("bbbbbbbb-0000").setName("storage").setAutoResolve(false).setMatchJson("{\"names\":[\"ALERT.STORAGE\"],\"key_regex\":\"\\\\[(\\\\w+)\\\\]\"}")
                .setRecoveryJson("{\"subject_regex\":\"(?i)recovered\"}").compile();
        List<Rule> r = Collections.singletonList(storage);
        e.handle(r, new Signal("alert", "1", "ALERT.STORAGE", "Low Available Storage in cluster [A]", null, w.now));
        e.handle(r, new Signal("alert", "2", "ALERT.STORAGE", "Low Available Storage in cluster [A] recovered", null, w.now.plusSeconds(10)));
        assertTrue(w.resolved.isEmpty());
        assertEquals(1, w.notes.size());
        assertEquals(Link.OPEN, w.links.get(0).getState());
    }

    @Test
    public void nothingIsTicketedForAlertsOlderThanTheStartupGrace() {
        Instant old = w.startupCutoff.minusSeconds(1);
        assertEquals(Outcome.suppressed_startup, e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", old)));
        assertTrue(w.created.isEmpty());
        assertTrue(w.links.isEmpty());
        // one inside the grace window is evaluated normally
        assertEquals(Outcome.ticketed, e.handle(rules, host("2", "Host disconnected, name: p1-hv01 (id:x)", w.startupCutoff.plusSeconds(1))));
    }

    @Test
    public void maintenanceSilencesFaults() {
        w.maintenance = true;
        assertEquals(Outcome.suppressed_maintenance, e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertTrue(w.created.isEmpty());
    }

    @Test
    public void anUnmappedResourceRaisesNothing() {
        w.target = Target.none("no mapping");
        assertEquals(Outcome.unmapped, e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertTrue(w.created.isEmpty());
    }

    @Test
    public void aSignalNoRuleMatchesIsNotTicketed() {
        assertEquals(Outcome.unmatched, e.handle(rules, new Signal("alert", "1", "ALERT.UPLOAD.FAILED", "Failed to register template", null, w.now)));
        host.setEnabled(false);
        assertEquals(Outcome.unmatched, e.handle(rules, host("2", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertTrue(w.created.isEmpty());
    }

    @Test
    public void floodControlCapsATickAndRaisesOneSummaryTicketPerHour() {
        w.maxPerTick = 3;
        w.maxPerClientHour = 100;
        for (int i = 0; i < 8; i++) {
            e.handle(rules, host("" + i, "Host disconnected, name: h" + i + " (id:x)", w.now));
        }
        assertEquals(3, w.created.size());
        assertEquals(5, w.count(Outcome.suppressed_flood));
        assertEquals(5, e.getFloodSuppressed());
        Rule flood = new Rule().setId(9).setUuid("ffffffff-0000").setName("flood").setSource("plugin").compile();
        e.endTick(flood, new Target(12L, null, false, null));
        assertEquals(4, w.created.size());
        assertTrue(w.created.get(3).contains("cs:flood:2026112900"));
        assertTrue(w.created.get(3).contains("5 signals suppressed"));
        // the next tick in the same hour adds a note to the same ticket rather than raising another
        e.beginTick();
        for (int i = 10; i < 16; i++) {
            e.handle(rules, host("" + i, "Host disconnected, name: h" + i + " (id:x)", w.now));
        }
        e.endTick(flood, new Target(12L, null, false, null));
        assertEquals(7, w.created.size());
        assertTrue(w.notes.get(w.notes.size() - 1).contains("more signals suppressed"));
    }

    @Test
    public void internalRulesAreExemptFromThePerClientHourCapButNotThePerTickCap() {
        w.maxPerClientHour = 2;
        for (int i = 0; i < 4; i++) {
            e.handle(rules, host("" + i, "Host disconnected, name: h" + i + " (id:x)", w.now));
        }
        assertEquals(4, w.created.size());
        assertEquals(0, w.count(Outcome.suppressed_flood));
    }

    @Test
    public void floodControlCapsTicketsPerClientPerHour() {
        host.setClientResolution(Rule.Resolution.DOMAIN);
        w.maxPerClientHour = 2;
        for (int i = 0; i < 4; i++) {
            e.handle(rules, host("" + i, "Host disconnected, name: h" + i + " (id:x)", w.now));
        }
        assertEquals(2, w.created.size());
        assertEquals(2, w.count(Outcome.suppressed_flood));
        // a repeat of a ticket that exists still correlates: flood control never blocks an update
        assertEquals(Outcome.correlated, e.handle(rules, host("9", "Host disconnected, name: h0 (id:x)", w.now.plusSeconds(5))));
    }

    @Test
    public void probeRecoveryResolvesOnlyWhenTheStateIsKnownHealthy() {
        Rule probed = new Rule().setId(3).setUuid("cccccccc-0000").setName("vm").setMatchJson("{\"names\":[\"ALERT.USERVM\"]}").setRecoveryJson("{\"probe\":\"vm_running\"}").compile();
        List<Rule> r = Collections.singletonList(probed);
        e.handle(r, new Signal("alert", "1", "ALERT.USERVM", "Unable to restart VM1", null, w.now));
        w.links.get(0).setRuleId(3L);
        w.probeAnswer = null;
        assertEquals(0, e.runProbes(r, w.probe()));
        w.probeAnswer = Boolean.FALSE;
        assertEquals(0, e.runProbes(r, w.probe()));
        assertTrue(w.resolved.isEmpty());
        w.probeAnswer = Boolean.TRUE;
        assertEquals(1, e.runProbes(r, w.probe()));
        assertEquals(Link.RESOLVED_BY_PLUGIN, w.links.get(0).getState());
        assertEquals(0, e.runProbes(r, w.probe()));
    }

    @Test
    public void dryRunKeepsLinksWithoutTicketsSoDedupeStillWorks() {
        w.createKind = CreateResult.Kind.DRY_RUN;
        assertEquals(Outcome.dry_run, e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now)));
        assertNull(w.links.get(0).getHaloTicketId());
        assertEquals(Outcome.correlated, e.handle(rules, host("2", "Host disconnected, name: p1-hv01 (id:x)", w.now.plusSeconds(60))));
        assertEquals(1, w.created.size());
        // a recovery in dry-run closes the would-be ticket locally; the fake resolve answers DRY_RUN
        w.resolveResult = ResolveResult.DRY_RUN;
        e.handle(rules, host("3", "Host is up, name: p1-hv01", w.now.plusSeconds(120)));
        assertEquals(Link.RESOLVED_BY_PLUGIN, w.links.get(0).getState());
    }

    @Test
    public void anUnconfirmedCreateIsRetriedAndLinkedOnceHaloConfirms() {
        w.createKind = CreateResult.Kind.PENDING;
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        Link l = w.links.get(0);
        assertNull(l.getHaloTicketId());
        assertEquals(1, l.getCreateAttempts());
        w.createKind = CreateResult.Kind.CREATED;
        assertEquals(1, e.retryPending(rules));
        assertNotNull(l.getHaloTicketId());
        assertEquals(0, e.retryPending(rules));
    }

    @Test
    public void retriesStopAfterTheAttemptCap() {
        w.createKind = CreateResult.Kind.PENDING;
        e.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        for (int i = 0; i < 10; i++) {
            e.retryPending(rules);
        }
        assertEquals(RuleEngine.MAX_CREATE_ATTEMPTS, w.links.get(0).getCreateAttempts());
        assertEquals(RuleEngine.MAX_CREATE_ATTEMPTS, w.created.size());
    }

    @Test
    public void metricsCountSignalsByOutcomeAndRaisedTickets() {
        org.apache.cloudstack.halopsa.core.metrics.HaloMetricsImpl metrics = new org.apache.cloudstack.halopsa.core.metrics.HaloMetricsImpl();
        RuleEngine me = new RuleEngine(w, w, w, w, w, w.settings, metrics, () -> w.now);
        me.beginTick();
        me.handle(rules, host("1", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        me.handle(rules, host("2", "Host disconnected, name: p1-hv01 (id:x)", w.now));
        w.maintenance = true;
        me.handle(rules, host("3", "Host disconnected, name: p9 (id:x)", w.now));
        w.maintenance = false;
        me.handle(rules, host("4", "Host disconnected, name: p8 (id:x)", w.startupCutoff.minusSeconds(5)));
        assertEquals(1.0, metrics.value("halopsa_signals_total", "outcome", "ticketed"), 0);
        assertEquals(1.0, metrics.value("halopsa_signals_total", "outcome", "correlated"), 0);
        assertEquals(1.0, metrics.value("halopsa_signals_total", "outcome", "suppressed_maintenance"), 0);
        assertEquals(1.0, metrics.value("halopsa_signals_total", "outcome", "suppressed_startup"), 0);
        assertEquals(1.0, metrics.value("halopsa_tickets_raised_total", "mode", "live"), 0);
        assertTrue(metrics.render().contains("halopsa_signals_total{outcome=\"ticketed\"} 1"));
    }

    @Test
    public void keysIgnoreChangingNumbersButNotEntities() {
        Rule r = new Rule().setUuid("dddddddd-1").setName("cap").setMatchJson("{\"names\":[\"ALERT.MEMORY\"]}").compile();
        Signal a = new Signal("alert", "1", "ALERT.MEMORY", "Memory 91% used in cluster [C1] pod [P1]", null, w.now);
        Signal b = new Signal("alert", "2", "ALERT.MEMORY", "Memory 94% used in cluster [C1] pod [P1]", null, w.now);
        Signal c = new Signal("alert", "3", "ALERT.MEMORY", "Memory 94% used in cluster [C2] pod [P1]", null, w.now);
        assertEquals(Keys.dedupeKey(r, a), Keys.dedupeKey(r, b));
        assertNotEquals(Keys.dedupeKey(r, a), Keys.dedupeKey(r, c));
        // whole numbers are ids, not readings: two hosts must not share a ticket
        assertNotEquals(Keys.dedupeKey(r, new Signal("alert", "5", "X", "Host down, 32", null, w.now)), Keys.dedupeKey(r, new Signal("alert", "6", "X", "Host down, 33", null, w.now)));
        assertTrue(Keys.dedupeKey(r, a).length() <= Keys.MAX);
        Signal longKey = new Signal("alert", "4", "X", "y", null, w.now).entity("vm", new String(new char[200]).replace('\0', 'u'), "n");
        assertTrue(Keys.dedupeKey(r, longKey).length() <= Keys.MAX);
        assertFalse(Keys.dedupeKey(r, a).contains(" "));
    }

    @Test
    public void ticketSummaryIsBoundedAndDetailsAreEscaped() {
        Signal s = new Signal("alert", "1", "ALERT.COMPUTE.HOST", "<b>Host</b> " + new String(new char[300]).replace('\0', 'x'), "content <script>", w.now);
        assertTrue(TicketText.summary(host, s).length() <= 100);
        String d = TicketText.details(host, s, w.now);
        assertFalse(d.contains("<script>"));
        assertTrue(d.contains("AWST"));
        assertTrue(d.contains("&lt;b&gt;Host"));
    }
}
